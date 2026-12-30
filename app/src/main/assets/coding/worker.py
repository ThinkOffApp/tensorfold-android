"""One request per isolated NewTermux process. Only the app supplies the root and operation."""
import codecs
import difflib
import fnmatch
import hashlib
import heapq
import json
import os
from pathlib import Path
import re
import selectors
import shutil
import signal
import stat
import subprocess
import sys
import tempfile
import time

MAX_FILE = 8 * 1024 * 1024
EOLS = {"lf": "\n", "crlf": "\r\n", "cr": "\r"}
STANDARD = re.compile(r"\r\n|[\r\n]")
UNICODE = re.compile(r"\r\n|[\r\n\v\f\x85\u2028\u2029]")


class Fault(Exception):
    def __init__(self, code, message, hint="Check the arguments and try again."):
        super().__init__(message)
        self.code, self.hint = code, hint


def failure(exc):
    errors = {FileNotFoundError: "NOT_FOUND", FileExistsError: "ALREADY_EXISTS",
              PermissionError: "PERMISSION_DENIED", IsADirectoryError: "IS_DIRECTORY",
              NotADirectoryError: "NOT_DIRECTORY", UnicodeError: "ENCODING_ERROR",
              OSError: "IO_ERROR", TimeoutError: "TIMEOUT", RuntimeError: "INVALID_PATH"}
    code = next((errors[t] for t in type(exc).__mro__ if t in errors), "INVALID_ARGUMENT")
    return {"ok": False, "error": {"code": getattr(exc, "code", code),
            "message": str(exc)[:512], "hint": getattr(exc, "hint", "Check the path and arguments.")}}


def validate(value, schema):
    kind = schema["type"]
    if type(value) is not {"object": dict, "integer": int, "boolean": bool,
                           "array": list, "string": str}[kind]:
        raise ValueError("Expected " + kind)
    if "enum" in schema and value not in schema["enum"]:
        raise ValueError("Expected one of " + ", ".join(schema["enum"]))
    if kind == "integer" and not schema.get("minimum", value) <= value <= schema.get("maximum", value):
        raise ValueError("Number out of range")
    if kind == "array":
        if not schema.get("minItems", 0) <= len(value) <= schema.get("maxItems", len(value)):
            raise ValueError("Unexpected item count")
        for item in value:
            validate(item, schema["items"])
    if kind == "object":
        for key in schema.get("required", []):
            if key not in value:
                raise ValueError("Missing " + key)
        for key, item in value.items():
            sub = schema.get("properties", {}).get(key, schema.get("additionalProperties"))
            if not sub:
                raise ValueError("Unknown argument " + key)
            validate(item, sub)


def packed(obj):
    return json.dumps(obj, ensure_ascii=False, separators=(",", ":")).encode("utf-8")


def version(data):
    return hashlib.sha256(data).hexdigest() if data is not None else None


def read_bytes(path):
    if not stat.S_ISREG(path.stat().st_mode):
        raise Fault("NOT_FILE", "Expected a regular file")
    with path.open("rb") as f:
        data = f.read(MAX_FILE + 1)
    if len(data) > MAX_FILE:
        raise Fault("FILE_TOO_LARGE", str(path), "Use a bounded shell command.")
    return data


def decode(data, encoding=None):
    bom = b""
    for prefix, enc in ((codecs.BOM_UTF8, "utf-8"), (codecs.BOM_UTF16_LE, "utf-16-le"),
                        (codecs.BOM_UTF16_BE, "utf-16-be")):
        if data.startswith(prefix):
            bom, encoding, data = prefix, enc, data[len(prefix):]
            break
    if not encoding and len(data) >= 4:
        sample = data[:512]
        for index, enc in ((1, "utf-16-le"), (0, "utf-16-be")):
            if sample[index::2].count(0) > len(sample) // 3 and 0 not in sample[1-index::2]:
                encoding = enc
                break
    encoding = encoding or "utf-8"
    text = data.decode(encoding)
    if "\0" in text or re.search(r"[\x01-\x06\x0e-\x1a\x1c-\x1f]", text):
        raise Fault("BINARY_FILE", "File contains binary data", "Choose a text file.")
    return text, encoding, bom


def breaks(args):
    return UNICODE if args.get("line_mode") == "unicode" else STANDARD


def lines(text, args):
    start = 0
    for match in breaks(args).finditer(text):
        yield text[start:match.end()]
        start = match.end()
    if start < len(text):
        yield text[start:]


def endings(text):
    counts = {s: 0 for s in EOLS.values()}
    for m in STANDARD.finditer(text):
        counts[m[0]] += 1
    kinds = [k for k, v in EOLS.items() if counts[v]]
    return (kinds[0] if len(kinds) == 1 else "mixed" if kinds else "none",
            max(counts, key=counts.get))


def read(path, args, budget):
    data = read_bytes(path)
    text, encoding, bom = decode(data, args.get("encoding"))
    if sum(["start_line" in args or "end_line" in args, "head" in args, "tail" in args]) > 1:
        raise ValueError("Choose one of range, head or tail")
    first = args.get("start_line", 1)
    if "tail" in args:
        first = max(1, sum(1 for _ in lines(text, args)) - args["tail"] + 1)
    last = args.get("end_line", args.get("head", sys.maxsize))
    if last < first:
        raise ValueError("end_line precedes start_line")
    result = dict(path=str(path), encoding=encoding, bom=bool(bom), version=version(data),
                  line_ending=endings(text)[0], final_newline=text.endswith(("\r", "\n")),
                  start_line=first, end_line=first - 1, truncated=False)
    indent = re.search(r"(?:\A|[\r\n])([ \t]+)\S", text)
    if indent:
        result["indentation"] = "tabs" if "\t" in indent[1] else "spaces"
    chunks = []
    for n, line in enumerate(lines(text, args), 1):
        if n < first:
            continue
        if n > last:
            break
        chunk = f"{n}: {line}" if args.get("append_loc") else line
        budget -= len(packed(chunk)) - 2
        if budget < 0:
            if not chunks:
                raise Fault("LINE_TOO_LONG", f"Line {n} exceeds the result budget", "Read a smaller slice with the shell.")
            result.update(truncated=True, next_line=n)
            break
        chunks.append(chunk)
        result["end_line"] = n
    return dict(result, content="".join(chunks))


def edit_text(text, args, eol):
    changes = []
    for edit in args["edits"]:
        old = edit["old_text"]
        if not old:
            raise ValueError("old_text cannot be empty")
        fragments = []
        for part in breaks(args).split(old):
            if args.get("match_whitespace"):
                fragments.append(r"(?<![ \t])[ \t]+(?![ \t])".join(map(re.escape, re.split("[ \t]+", part))))
            else:
                fragments.append(re.escape(part))
        separator = r"(?:\r\n|\r(?!\n)|(?<!\r)\n)"
        if args.get("line_mode") == "unicode":
            separator = r"(?:" + separator + r"|[\v\f\x85\u2028\u2029])"
        expr = re.compile(separator.join(fragments))
        match = expr.search(text)
        if not match:
            raise Fault("NO_MATCH", "old_text was not found", "Read the file again.")
        if expr.search(text, match.start() + 1):
            raise Fault("AMBIGUOUS_MATCH", "old_text is not unique", "Include adjacent lines.")
        changes.append((match.start(), match.end(), breaks(args).sub(eol, edit["new_text"])))
    output, pos = [], 0
    for start, end, new in sorted(changes):
        if start < pos:
            raise Fault("OVERLAPPING_EDITS", "Edits overlap")
        output.extend([text[pos:start], new])
        pos = end
    return "".join(output) + text[pos:]


def glob(pattern, rel):
    # Match complete components. ** alone spans zero or more directories.
    parts, names = pattern.split("/"), rel.split("/")
    if len(parts) == 1:
        return fnmatch.fnmatchcase(names[-1], pattern)
    indexes = {0}
    for part in parts:
        if not indexes:
            return False
        if part == "**":
            indexes = set(range(min(indexes), len(names) + 1))
        else:
            indexes = {i + 1 for i in indexes if i < len(names) and fnmatch.fnmatchcase(names[i], part)}
    return len(names) in indexes


def conventions(path, root):
    # Only read local text settings. Running Git in a project could execute hooks.
    attrs = {}
    directory = path.parent
    editor = True
    while directory.is_relative_to(root):
        for filename in (".editorconfig", ".gitattributes"):
            config = directory / filename
            if config.is_symlink() or not config.is_file():
                continue
            rel = path.relative_to(directory).as_posix()
            settings, active = {}, False
            for line in read_bytes(config).decode("utf-8-sig", "replace").splitlines():
                line = line.strip()
                if not line or line.startswith(("#", ";")):
                    continue
                if filename == ".gitattributes":
                    pattern, *values = line.split()
                    if glob(pattern.lstrip("/"), rel):
                        for field in values:
                            if field.startswith("eol="):
                                settings["git_eol"] = field[4:]
                elif editor and line.startswith("[") and line.endswith("]"):
                    pattern = line[1:-1].lstrip("/")
                    group = re.search(r"\{([^{}]+)\}", pattern)
                    patterns = [pattern.replace(group[0], v) for v in group[1].split(",")] if group else [pattern]
                    active = any(glob(p, rel) for p in patterns)
                elif editor and "=" in line:
                    k, v = [s.strip().lower() for s in line.split("=", 1)]
                    if k == "root" or active:
                        settings[k] = v
            if settings.pop("root", "") == "true":
                editor = False
            attrs = {**settings, **attrs}
        if directory == root:
            break
        directory = directory.parent
    return attrs

def publish_new(source, destination):
    # Some Python builds omit os.link even on filesystems supporting atomic no-replace renames.
    import ctypes
    rename = getattr(ctypes.CDLL(None, use_errno=True), "renameat2", None)
    if rename is not None:
        at_fdcwd, noreplace = -100, 1
        if rename(at_fdcwd, os.fsencode(source), at_fdcwd, os.fsencode(destination), noreplace) != 0:
            err = ctypes.get_errno()
            raise OSError(err, os.strerror(err), str(destination))
    elif hasattr(os, "link"):
        os.link(source, destination)
        source.unlink()
    else:
        raise Fault("UNSUPPORTED", "Atomic file creation unavailable on this provider")


def identity(path):
    s = path.stat()
    return f"{s.st_dev}:{s.st_ino}"


class Workspace:
    def __init__(self, request):
        root = Path(request["workspace_root"])
        if root != root.resolve(strict=True) or identity(root) != request["identity"]:
            raise Fault("ROOT_CHANGED", "Project directory changed", "Ask the user to select the project again.")
        self.root = root
        self.cwd = root
        self.cwd = self.resolve(request["cwd"])
        self.budget = request["budget"] - 768
        self.rules = request.get("rules")
        self.op = request["operation"]
        self.command_config = request.get("command_config", {})

    def resolve(self, name, writing=False):
        if not name or any(ord(c) < 32 for c in name):
            raise ValueError("Expected a path without control characters")
        path = self.cwd / Path(name).expanduser()
        if writing and path.is_symlink():
            raise Fault("SYMLINK", "Use the target path to modify a symbolic link")
        real = path.resolve()
        if not real.is_relative_to(self.root):
            raise Fault("OUTSIDE_WORKSPACE", "Path leaves the selected project",
                        "Ask the user to select another workspace.")
        return real

    def authorize(self, path, directory=False):
        # An absent rules field means the user approved this exact request once.
        # A remembered rule must cover every resolved operand, including both ends of a move.
        if self.rules is None:
            return
        for rule in self.rules:
            base = Path(rule["directory"])
            if rule["operation"] != self.op or not path.is_relative_to(base):
                continue
            if base.resolve() != base or not base.is_dir() or identity(base) != rule["identity"]:
                continue
            pattern = rule["pattern"]
            if pattern == "**" or (not directory and path != base and glob(pattern, path.relative_to(base).as_posix())):
                return
        raise Fault("APPROVAL_REQUIRED", "No matching directory grant")

    def info(self):
        env, wrapper = command_environment(self.command_config)
        names = "python git clang make cmake java javac gradle aapt2 sdkmanager adb node cargo rg curl termux-download termux-chroot"
        available = [name for name in names.split() if shutil.which(name, path=env.get("PATH"))]
        return dict(provider="newtermux", cwd=str(self.cwd), workspace_root=str(self.root),
                    commands_missing=[name for name in names.split() if name not in available],
                    android_platforms=android_platforms(env),
                    commands_on_path=available, command_wrapper=str(wrapper) if wrapper else None,
                    wrapper_ready=not wrapper or (wrapper.is_file() and os.access(wrapper, os.X_OK)),
                    shell=shell_path(), capabilities=dict(read=os.access(self.cwd, os.R_OK),
                    write=os.access(self.cwd, os.W_OK), execute=os.access(self.cwd, os.X_OK),
                    symlinks=hasattr(os, "symlink"), hardlinks=hasattr(os, "link"),
                    git="git" in available))

    def prepare(self, path, args, transform=None):
        self.authorize(path)
        exists = path.exists()
        if exists and args.get("create_only"):
            raise FileExistsError(str(path))
        if not exists and "edits" in args:
            raise FileNotFoundError(str(path))
        old = read_bytes(path) if exists else None
        if "expected_version" in args and args["expected_version"] != version(old):
            raise Fault("VERSION_CONFLICT", "File version changed", "Read the current version and reapply the change.")
        settings = {} if exists else conventions(path, self.root)
        charset = settings.get("charset")
        default = {"utf-8-bom": "utf-8-sig", "utf-16le": "utf-16-le", "utf-16be": "utf-16-be",
                   "latin1": "latin-1"}.get(charset, "utf-8")
        before, encoding, bom = decode(old or b"", args.get("encoding") if exists else None)
        if not exists:
            encoding = args.get("encoding", default)
        ending = args.get("line_ending", settings.get("git_eol", settings.get("end_of_line")))
        eol = EOLS.get(ending, endings(before)[1])
        if transform:
            after = transform(before, eol)
        elif "edits" in args:
            after = edit_text(before, args, eol)
        else:
            content = args["content"]
            if ending != "preserve":
                content = STANDARD.sub(eol, content)
            after = (before if self.op == "append_file" else "") + content
        if "\0" in after:
            raise ValueError("NUL in text")
        data = bom + after.encode(encoding)
        if len(data) > MAX_FILE:
            raise Fault("FILE_TOO_LARGE", "Result exceeds text file limit")
        result = dict(path=str(path), bytes=len(data), version=version(data), changed=old != data,
                      dry_run=args.get("dry_run", False), edits_applied=0)
        if result["dry_run"]:
            diff = difflib.unified_diff(list(lines(before, {})), list(lines(after, {})),
                                        fromfile=str(path) if exists else "/dev/null", tofile=str(path))
            parts, space = [], self.budget
            for line in diff:
                space -= len(packed(line))
                if space < 0:
                    result["truncated"] = True
                    break
                parts.append(line if line.endswith(("\n", "\r")) else line + "\n\\ No newline at end of file\n")
            result["diff"] = "".join(parts)
        elif result["changed"]:
            result["edits_applied"] = len(args.get("edits", []))
        return path, old, data, result

    def commit(self, prepared):
        path, old, data, result = prepared
        if result["dry_run"] or not result["changed"]:
            return result
        path.parent.mkdir(parents=True, exist_ok=True)
        if self.resolve(str(path), True) != path:
            raise Fault("VERSION_CONFLICT", "Path changed")
        with tempfile.NamedTemporaryFile(dir=path.parent, delete=False) as f:
            tmp = Path(f.name)
            try:
                f.write(data)
                f.flush()
                os.fsync(f.fileno())
                if self.resolve(str(path), True) != path:
                    raise Fault("VERSION_CONFLICT", "Path changed")
                self.authorize(path)
                if old is None:
                    publish_new(tmp, path)
                else:
                    if old != read_bytes(path):
                        raise Fault("VERSION_CONFLICT", "File changed during write", "Read it again.")
                    tmp.chmod(stat.S_IMODE(path.stat().st_mode) & 0o777)
                    os.replace(tmp, path)
            finally:
                tmp.unlink(missing_ok=True)
        return result

    def patch(self, args):
        patch = STANDARD.split(args["patch"])
        if patch[-1] == "":
            patch.pop()
        i, pending, seen = 0, [], set()
        while i < len(patch):
            if patch[i].startswith(("diff --git ", "index ", "new file mode 100644")):
                i += 1
                continue
            if not patch[i].startswith("--- ") or not patch[i+1].startswith("+++ "):
                raise ValueError("Expected unified diff file headers")
            src, dst = [line[4:].split("\t")[0] for line in patch[i:i+2]]
            create = src == "/dev/null"
            if (not create and src != dst) or create:
                if dst.startswith("b/") and (create or src.startswith("a/")):
                    src, dst = src[2:], dst[2:]
            if (not create and src != dst) or Path(dst).is_absolute() or ".." in Path(dst).parts:
                raise ValueError("Use relative paths. Renames and deletions are unsupported.")
            path = self.resolve(dst, True)
            self.authorize(path)
            if path in seen or not create and not path.exists():
                raise ValueError("Duplicate or missing patch target")
            seen.add(path)
            i += 2

            def apply(text, eol):
                nonlocal i
                original, out, pos = list(lines(text, {})), [], 0
                if i >= len(patch) or not patch[i].startswith("@@ "):
                    raise ValueError("Missing patch hunk")
                while i < len(patch) and patch[i].startswith("@@ "):
                    match = re.fullmatch(r"@@ -(\d+)(?:,(\d+))? \+(\d+)(?:,(\d+))? @@.*", patch[i])
                    if not match:
                        raise ValueError("Invalid hunk")
                    start, minus, new_start, plus = [int(n or 1) for n in match.groups()]
                    start -= int(minus > 0)
                    if not pos <= start <= len(original):
                        raise ValueError("Invalid hunk range")
                    out.extend(original[pos:start])
                    if len(out) != new_start - int(plus > 0):
                        raise ValueError("Inconsistent hunk positions")
                    pos, i = start, i + 1
                    while minus or plus:
                        sign, body = patch[i][0], patch[i][1:]
                        i += 1
                        eof = i < len(patch) and patch[i] == "\\ No newline at end of file"
                        i += int(eof)
                        if sign not in (" ", "+", "-") or (sign != "+" and not minus) or (sign != "-" and not plus):
                            raise ValueError("Invalid hunk line")
                        if sign != "+":
                            if (pos >= len(original) or original[pos].rstrip("\r\n") != body
                                    or original[pos].endswith(("\n", "\r")) == eof):
                                raise Fault("NO_MATCH", "Hunk does not match " + dst, "Read the file again.")
                            if sign == " ":
                                out.append(original[pos])
                            pos += 1
                            minus -= 1
                        if sign == "+":
                            out.append(body + ("" if eof else eol))
                        if sign != "-":
                            plus -= 1
                        if min(minus, plus) < 0:
                            raise ValueError("Invalid hunk lengths")
                return "".join(out + original[pos:])
            pending.append(self.prepare(path, dict(args, create_only=create), apply))
            if sum(len(item[2]) + len(item[1] or b"") for item in pending) > 4 * MAX_FILE:
                raise Fault("PATCH_TOO_LARGE", "Too much data for one patch", "Split the patch.")
        if not pending:
            raise ValueError("Empty patch")
        # Never publish a patch that would subsequently be reported as a size failure.
        report = dict(files=[item[3] for item in pending])
        if len(packed(report)) > self.budget:
            raise Fault("RESULT_TOO_LARGE", "Patch summary exceeds budget", "Split the patch.")
        for item in pending:
            self.commit(item)
        return report

    def walk(self, base, args):
        follow = args.get("follow_symlinks", False)
        depth = args.get("max_depth", 0)
        seen = set()
        ignore = args.get("respect_gitignore", True)
        parents = []
        if ignore:
            for ancestor in reversed(base.parents):
                if ancestor.is_relative_to(self.root):
                    parents.extend(ignore_rules(ancestor))
        stack = [(base, 0, parents)]
        while stack:
            path, level, rules = stack.pop()
            if path.is_symlink() and not follow:
                continue
            real = path.resolve()
            if not real.is_relative_to(self.root):
                continue
            if path.is_symlink():
                self.authorize(real, True)
            directory = real.is_dir()
            if level:
                rel = path.relative_to(base).as_posix()
                if not args.get("include_hidden") and path.name.startswith("."):
                    continue
                if ignore and ignored(path, directory, rules):
                    continue
                if args.get("exclude") and glob(args["exclude"], rel):
                    continue
            else:
                rel = path.name
            if not directory or level:
                if glob(args.get("include", "**"), rel):
                    yield real, directory, level
            if directory and (not depth or level < depth) and real not in seen:
                seen.add(real)
                rules = rules + ignore_rules(real) if ignore else rules
                stack.extend((p, level+1, rules) for p in sorted(real.iterdir(), reverse=True))

    def search(self, args):
        base = self.resolve(args.get("path", "."))
        self.authorize(base, True)
        if not base.exists():
            raise FileNotFoundError(str(base))
        grep = self.op == "grep_search"
        tree = self.op == "directory_tree"
        kind = args.get("type", "all" if tree else "file")
        if grep:
            pattern = re.escape(args["pattern"]) if args.get("literal") else args["pattern"]
            regex = re.compile(pattern, re.I if args.get("ignore_case") else 0)
        offset, limit = args.get("offset", 0), args.get("limit", 100)
        items, count, skipped, space = [], 0, 0, self.budget
        context = args.get("context_lines", 0)

        def matches():
            nonlocal skipped
            for path, directory, level in self.walk(base, args):
                display = os.path.relpath(path, self.cwd)
                if not grep:
                    if kind == "all" or kind == ("dir" if directory else "file"):
                        yield dict(path=display, type="dir" if directory else "file", depth=level) if tree else display
                    continue
                if directory:
                    continue
                try:
                    text = decode(read_bytes(path))[0]
                except (Fault, UnicodeError, OSError):
                    skipped += 1
                    continue
                content = list(lines(text, args)) if context else lines(text, args)
                for n, line in enumerate(content, 1):
                    value = breaks(args).sub("", line)
                    if not regex.search(value):
                        continue
                    if args.get("files_only"):
                        yield display
                        break
                    item = dict(path=display, line=n, text=value)
                    if context:
                        item["before"] = content[max(0, n-1-context):n-1]
                        item["after"] = content[n:n+context]
                    yield item

        candidates = matches()
        query = args.get("query", "").casefold() if self.op == "file_glob_search" else ""
        if query:
            # Rank across the whole tree before applying the popup or page limit.
            def rank(path):
                name = os.path.basename(path).casefold()
                return (0 if name == query else 1 if name.startswith(query) else 2, path.casefold(), path)
            def contains(path):
                target = path if "/" in query else os.path.basename(path)
                return query in target.casefold()
            candidates = heapq.nsmallest(offset + limit + 1, filter(contains, candidates), key=rank)
        for item in candidates:
            count += 1
            if args.get("count_only") or count <= offset:
                continue
            space -= len(packed(item)) + 1
            if space < 0 or len(items) >= limit:
                if not items:
                    raise Fault("RESULT_TOO_LARGE", "First match exceeds budget", "Use files_only or less context.")
                return dict(matches=items, truncated=True, next_offset=offset+len(items), skipped=skipped)
            items.append(item)
        if args.get("count_only"):
            return dict(count=count, skipped=skipped)
        return dict(matches=items, truncated=False, skipped=skipped)

    def invoke(self, args, token):
        op = self.op
        if op == "get_info":
            return self.info()
        if op == "exec_shell_command":
            if self.rules is not None:
                raise Fault("APPROVAL_REQUIRED", "Shell requires approval per command")
            return run_shell(self.resolve(args.get("cwd", ".")), args, self.budget, token, self.command_config)
        if op == "apply_patch":
            return self.patch(args)
        if op in ("directory_tree", "file_glob_search", "grep_search"):
            return self.search(args)
        if op == "read_multiple_files":
            files = []
            for name in args["paths"]:
                try:
                    path = self.resolve(name)
                    self.authorize(path)
                    files.append(dict(ok=True, **read(path, args, self.budget // len(args["paths"]))))
                except (ValueError, OSError, Fault) as exc:
                    if getattr(exc, "code", None) == "APPROVAL_REQUIRED":
                        raise
                    files.append(dict(path=name, **failure(exc)))
            return dict(files=files)
        if op in ("move_file", "copy_file"):
            src, dst = [self.resolve(args[k], True) for k in ("source", "destination")]
            self.authorize(src)
            self.authorize(dst)
            if not src.is_file():
                raise ValueError("Expected a regular file")
            dst.parent.mkdir(parents=True, exist_ok=True)
            if op == "move_file":
                publish_new(src, dst)
            else:
                data = read_bytes(src)
                self.commit((dst, None, data, dict(changed=True, dry_run=False)))
                dst.chmod(src.stat().st_mode & 0o777)
            return dict(source=str(src), destination=str(dst))
        write = op in ("write_file", "edit_file", "append_file", "create_directory")
        path = self.resolve(args["path"], write)
        self.authorize(path, op in ("create_directory", "set_working_directory"))
        if op == "set_working_directory":
            if not path.is_dir():
                raise NotADirectoryError(str(path))
            return dict(cwd=str(path))
        if op == "get_file_info":
            s = path.stat()
            result = dict(path=str(path), type="dir" if path.is_dir() else "file",
                          size=s.st_size, mode=oct(stat.S_IMODE(s.st_mode)), modified_ms=s.st_mtime_ns // 1000000)
            if path.is_file() and s.st_size <= MAX_FILE:
                result["version"] = version(read_bytes(path))
            return result
        if op == "read_file":
            return read(path, args, self.budget)
        if op == "create_directory":
            path.mkdir(parents=True, exist_ok=True)
            return dict(path=str(path))
        if write:
            return self.commit(self.prepare(path, args))
        raise ValueError("Unknown operation")


def ignore_rules(directory):
    config = directory / ".gitignore"
    if config.is_symlink() or not config.is_file():
        return []
    rules = []
    for line in read_bytes(config).decode("utf-8", "replace").splitlines():
        line = line.rstrip()
        if not line or line.startswith("#"):
            continue
        invert = line.startswith("!")
        pattern = line[int(invert):].rstrip("/")
        if pattern.startswith("/"):
            pattern = "./" + pattern[1:]
        rules.append((directory, pattern, line.endswith("/"), invert))
    return rules


def ignored(path, directory, rules):
    if path.name == ".git":
        return True
    for base, pattern, only_dirs, invert in reversed(rules):
        if (only_dirs and not directory) or not path.is_relative_to(base):
            continue
        rel = path.relative_to(base).as_posix()
        if glob(pattern, "./" + rel if pattern.startswith("./") else rel):
            return not invert
    return False


def shell_path():
    return os.environ.get("SHELL") or shutil.which("sh") or "/system/bin/sh"


def cancel_path(token):
    if not re.fullmatch("[a-f0-9]{32}", token):
        raise ValueError("Invalid command token")
    return Path(tempfile.gettempdir()) / ("lf-cancel-" + token)


def android_platforms(env):
    """Report usable platform IDs without exposing environment values or SDK paths."""
    sdk = env.get("ANDROID_HOME") or env.get("ANDROID_SDK_ROOT")
    if not sdk or not os.path.isabs(sdk):
        return []
    try:
        return sorted(p.name for p in (Path(sdk) / "platforms").iterdir()
                      if re.fullmatch(r"android-[0-9]+", p.name) and (p / "android.jar").is_file())
    except OSError:
        return []


def command_environment(config):
    """Resolve operator choices before applying any command-specific environment."""
    env = os.environ.copy()
    paths = []
    prefix = env.get("PREFIX")
    if prefix and os.path.isabs(prefix):
        # RUN_COMMAND and interactive terminals do not necessarily have the same setup.
        # Preserve explicit settings. Never run a profile or infer paths from the project.
        base = env.get("PATH", "").split(os.pathsep)
        for directory in (str(Path(prefix) / "bin"), "/system/bin"):
            if directory not in base:
                base.append(directory)
        env["PATH"] = os.pathsep.join(filter(None, base))
        if not env.get("JAVA_HOME"):
            javac = shutil.which("javac", path=str(Path(prefix) / "bin"))
            if javac:
                jdk = Path(javac).resolve().parent.parent
                if (jdk / "bin/java").is_file() and (jdk / "release").is_file():
                    env["JAVA_HOME"] = str(jdk)
        sdk = env.get("ANDROID_HOME") or env.get("ANDROID_SDK_ROOT")
        if not sdk:
            for candidate in (Path.home() / "Android/Sdk", Path(prefix) / "share/android-sdk"):
                if (candidate / "platforms").is_dir():
                    sdk = str(candidate)
                    break
        if sdk and os.path.isabs(sdk):
            for key in ("ANDROID_HOME", "ANDROID_SDK_ROOT"):
                if not env.get(key):
                    env[key] = sdk
            for child in ("platform-tools", "cmdline-tools/latest/bin"):
                tools = Path(sdk) / child
                if tools.is_dir() and str(tools) not in env["PATH"].split(os.pathsep):
                    env["PATH"] += os.pathsep + str(tools)
    for entry in config.get("paths", []):
        if not entry.startswith(("/", "~/")) or ":" in entry or any(ord(c) < 32 for c in entry):
            raise ValueError("Expected an absolute PATH directory or ~/directory")
        paths.append(str(Path(entry).expanduser()))
    if paths:
        if env.get("PATH"):
            paths.append(env["PATH"])
        env["PATH"] = os.pathsep.join(paths)
    wrapper = Path.home() / ".local/bin/localfrontier-command-wrapper" if config.get("wrapper") else None
    return env, wrapper


def run_shell(cwd, args, budget, token, config):
    env, wrapper = command_environment(config)
    argv = [shell_path(), "-c", args["command"]]
    if wrapper:
        if not wrapper.is_file() or not os.access(wrapper, os.X_OK):
            raise Fault("WRAPPER_UNAVAILABLE", "localfrontier-command-wrapper is missing or not executable",
                        "Check + → Command environment or disable the wrapper.")
        argv.insert(0, str(wrapper))
    env.update(args.get("env", {}))
    cancel = cancel_path(token)
    limit = min(args.get("max_output_size", budget), budget)
    start = time.monotonic()
    deadline = start + args.get("timeout", 60)
    buffers = {"stdout": bytearray(), "stderr": bytearray()}
    truncated = False
    reason = None
    with tempfile.TemporaryFile() as stdin, selectors.DefaultSelector() as selector:
        stdin.write(args.get("stdin", "").encode())
        stdin.seek(0)
        proc = subprocess.Popen(argv, stdin=stdin,
                                stdout=subprocess.PIPE, stderr=subprocess.PIPE, cwd=cwd,
                                env=env, start_new_session=True)
        try:
            for name in buffers:
                selector.register(getattr(proc, name), selectors.EVENT_READ, name)
            # A capture limit is never a reason to close a pipe. Drain both
            # streams even after the shell exits or a stop is requested.
            while selector.get_map() or proc.poll() is None:
                now = time.monotonic()
                if reason is None and (now >= deadline or cancel.exists()):
                    reason = "CANCELLED" if cancel.exists() else "TIMEOUT"
                    try:
                        os.killpg(proc.pid, signal.SIGKILL)
                    except ProcessLookupError:
                        pass
                    # A detached process can retain a writer indefinitely.
                    deadline = now + 0.5
                if reason and now >= deadline:
                    truncated |= bool(selector.get_map())
                    break
                # Stop waits only for bytes already available. Never spend the
                # safety window waiting for a detached writer to close its fd.
                ready = selector.select(0 if reason else min(0.2, deadline - now))
                if reason and not ready:
                    truncated |= bool(selector.get_map())
                    break
                for key, _ in ready:
                    data = os.read(key.fd, 65536)
                    if not data:
                        selector.unregister(key.fileobj)
                        continue
                    buf = buffers[key.data]
                    room = limit - sum(map(len, buffers.values()))
                    buf.extend(data[:room])
                    truncated |= len(data) > room
        finally:
            if proc.poll() is None and reason is None:
                try:
                    os.killpg(proc.pid, signal.SIGKILL)
                except ProcessLookupError:
                    pass
            proc.wait()
            proc.stdout.close()
            proc.stderr.close()
            cancel.unlink(missing_ok=True)
    result = dict(exit_code=proc.returncode, cwd=str(cwd), truncated=truncated,
                  duration_ms=int((time.monotonic()-start)*1000),
                  **{k: v.decode("utf-8", "replace") for k, v in buffers.items()})
    if reason:
        result.update(failure(Fault(reason, "Command stopped", "Check for partial changes.")))
    elif proc.returncode == 127:
        result.update(failure(Fault("COMMAND_FAILED", "Command exited with 127",
                                    "Check stderr, get_info and + → Command environment for missing programs or PATH entries.")))
    elif proc.returncode:
        result.update(failure(Fault("COMMAND_FAILED", f"Command exited with {proc.returncode}", "Check stdout and stderr.")))
    while len(packed(result)) > budget and (result["stdout"] or result["stderr"]):
        key = max(buffers, key=lambda k: len(result[k]))
        result[key] = result[key][:len(result[key]) * 3 // 4]
        result["truncated"] = True
    return result


def dispatch(request, catalog):
    op, args = request["operation"], request["arguments"]
    if op == "_install_wrapper":
        target = Path.home() / ".local/bin/localfrontier-command-wrapper"
        target.parent.mkdir(mode=0o700, parents=True, exist_ok=True)
        if target.parent.resolve() != target.parent:
            raise ValueError("Choose a non-symlinked ~/.local/bin")
        with target.open("x", encoding="utf-8") as script:
            script.write(request["wrapper_source"])
            script.flush()
            os.fchmod(script.fileno(), 0o700)
        return {}
    if op == "_cancel":
        cancel_path(request["token"]).touch(exist_ok=False)
        return {}
    if op == "_open":
        path = Path(args["path"]).expanduser()
        if not path.is_absolute() or any(ord(c) < 32 for c in str(path)):
            raise ValueError("Choose an absolute directory or a path under ~/")
        if args.get("create"):
            path.mkdir(parents=True, exist_ok=True)
        path = path.resolve(strict=True)
        if path == Path("/"):
            raise ValueError("Select a project, not the filesystem root")
        if not path.is_dir():
            raise NotADirectoryError(str(path))
        return dict(provider="newtermux", workspace_root=str(path), cwd=str(path), identity=identity(path))
    ws = Workspace(request)
    if op == "_grant":
        base = ws.resolve(args["directory"])
        if not base.is_dir():
            raise NotADirectoryError(str(base))
        return dict(directory=str(base), identity=identity(base))
    schema = next((s["parameters"] for s in catalog if s["name"] == op), None)
    if schema is None:
        raise ValueError("Unknown operation")
    validate(args, schema)
    return ws.invoke(args, request.get("token"))


def timed_out(*_):
    raise TimeoutError("Operation timed out")


if __name__ == "__main__":
    try:
        # The Android adapter bundles the catalog with the source in the isolated interpreter.
        if "CATALOG" not in globals():
            CATALOG = Path(__file__).with_name("tools.json").read_text()
        request = json.load(sys.stdin)
        signal.signal(signal.SIGALRM, timed_out)
        signal.alarm(30 + (request["arguments"].get("timeout", 60)
                           if request["operation"] == "exec_shell_command" else 0))
        response = {"ok": True, **dispatch(request, json.loads(CATALOG))}
        if len(packed(response)) > request["budget"]:
            raise Fault("RESULT_TOO_LARGE", "Result exceeds the request budget", "Request a smaller range or fewer files.")
    except Exception as error:
        response = failure(error)
    sys.stdout.buffer.write(packed(response))
