package com.thinkoff.tensorfold;

import android.content.Context;

import java.io.File;
import java.io.BufferedReader;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Qwen4's logical model folders backed by a content-addressed shard store. */
final class ModelStore {
    private static final String PENDING = "model-pending.tsv";
    static final String MAP_FILE = "model-files.tsv";
    private static final String STORE_DIR = "model-store/sha256";

    static final class Mapping {
        final String sha256;
        final long size;
        final File file;
        Mapping(String sha256, long size, File file) {
            this.sha256 = sha256.toLowerCase(java.util.Locale.ROOT);
            this.size = size;
            this.file = file;
        }
    }

    interface MigrationProgress {
        void update(long moved, long total, String file);
    }

    private ModelStore() {}

    static boolean usesSharedStore(ModelSpec spec) {
        return spec != null && spec.isQwen4();
    }

    static boolean isCheckpointShard(String path) {
        return path != null && path.startsWith("model-") && path.endsWith(".safetensors");
    }

    static File target(Context context, ModelSpec spec, ModelDownloader.ManifestFile manifestFile) {
        File modelDir = spec.dir(context);
        return target(modelDir, spec, manifestFile);
    }

    static File target(File modelDir, ModelSpec spec, ModelDownloader.ManifestFile manifestFile) {
        if (usesSharedStore(spec) && isCheckpointShard(manifestFile.path)) {
            File mapped = mappedTarget(modelDir, manifestFile);
            if (mapped != null) return mapped;
            return defaultTarget(modelDir, manifestFile);
        }
        return new File(modelDir, manifestFile.path);
    }

    static File target(File modelDir, ModelDownloader.ManifestFile manifestFile) {
        if (isQwenDir(modelDir) && isCheckpointShard(manifestFile.path)) {
            File mapped = mappedTarget(modelDir, manifestFile);
            if (mapped != null) return mapped;
            return defaultTarget(modelDir, manifestFile);
        }
        return new File(modelDir, manifestFile.path);
    }

    static File part(File target) {
        return new File(target.getPath() + ".part");
    }

    static File objectFile(File modelDir, String sha256, long size) {
        File base = modelDir.getParentFile();
        return new File(new File(base, STORE_DIR), sha256.toLowerCase(java.util.Locale.ROOT) + "-" + size);
    }

    private static File defaultTarget(File modelDir, ModelDownloader.ManifestFile manifestFile) {
        File object = objectFile(modelDir, manifestFile.sha256, manifestFile.size);
        File legacy = new File(modelDir, manifestFile.path);
        return object.isFile() || !legacy.isFile() ? object : legacy;
    }

    private static File mappedTarget(File modelDir, ModelDownloader.ManifestFile manifestFile) {
        try {
            Mapping mapped = readMap(modelDir).get(manifestFile.path);
            return mapped != null && mapped.sha256.equalsIgnoreCase(manifestFile.sha256)
                    && mapped.size == manifestFile.size && mapped.file.isFile()
                    && mapped.file.length() == manifestFile.size ? mapped.file : null;
        } catch (IOException ignored) {
            return null;
        }
    }

    static File resolveNamedFile(File modelDir, String logicalName) throws IOException {
        File direct = new File(modelDir, logicalName);
        Mapping mapped = isQwenDir(modelDir) ? readMap(modelDir).get(logicalName) : null;
        return mapped == null ? direct : mapped.file;
    }

    static File resolveFile(File modelDir, ModelDownloader.ManifestFile manifestFile) throws IOException {
        File content = target(modelDir, manifestFile);
        if (content.isFile() || isQwenDir(modelDir) && isCheckpointShard(manifestFile.path)) return content;
        return resolveNamedFile(modelDir, manifestFile.path);
    }

    static void writeMap(File modelDir, Map<String, Mapping> files) throws IOException {
        if (!isQwenDir(modelDir)) return;
        if (!modelDir.isDirectory() && !modelDir.mkdirs()) throw new IOException("Could not create model folder for its shard map");
        writeRows(modelDir, MAP_FILE, files);
    }

    private static void writeRows(File modelDir, String filename, Map<String, Mapping> files) throws IOException {
        File tmp = new File(modelDir, filename + ".tmp");
        try (OutputStream out = new FileOutputStream(tmp)) {
            out.write("schema\t1\nlogical_name\tsha256\tsize\tphysical_path\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            List<String> names = new ArrayList<>(files.keySet());
            java.util.Collections.sort(names);
            for (String name : names) {
                Mapping mapping = files.get(name);
                if (!isCheckpointShard(name) || mapping == null) continue;
                String path = mapping.file.getAbsolutePath();
                if (name.indexOf('\t') >= 0 || name.indexOf('\n') >= 0 || path.indexOf('\t') >= 0 || path.indexOf('\n') >= 0) {
                    throw new IOException("A mapped filename or path cannot be represented in model-files.tsv");
                }
                String row = name + "\t" + mapping.sha256 + "\t" + mapping.size + "\t" + path + "\n";
                out.write(row.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
            out.flush();
            ((FileOutputStream) out).getFD().sync();
        }
        File dest = new File(modelDir, filename);
        try {
            java.nio.file.Files.move(tmp.toPath(), dest.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        } catch (java.nio.file.AtomicMoveNotSupportedException e) {
            java.nio.file.Files.move(tmp.toPath(), dest.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
    }

    static Map<String, Mapping> readMap(File modelDir) throws IOException {
        return readRows(new File(modelDir, MAP_FILE));
    }

    // Keep the installed map intact during updates. Reserve every target before
    // publishing the first completed shard, including across process death.
    static void reserveDownload(File dir, ModelDownloader.Manifest manifest) throws IOException {
        Map<String, Mapping> rows = new HashMap<>();
        for (ModelDownloader.ManifestFile f : manifest.files)
            if (isCheckpointShard(f.path))
                rows.put(f.path, new Mapping(f.sha256, f.size, target(dir, f)));
        writeRows(dir, PENDING, rows);
    }

    static Set<String> references(File dir) throws IOException {
        Set<String> refs = new HashSet<>();
        for (String name : new String[]{MAP_FILE, PENDING})
            for (Mapping m : readRows(new File(dir, name)).values()) refs.add(canonical(m.file));
        return refs;
    }

    private static Map<String, Mapping> readRows(File file) throws IOException {
        Map<String, Mapping> out = new HashMap<>();
        if (!file.exists()) return out;
        if (!file.isFile()) throw new IOException("Expected mapping file at " + file);
        try (BufferedReader in = new BufferedReader(new InputStreamReader(new FileInputStream(file), java.nio.charset.StandardCharsets.UTF_8))) {
            String line;
            boolean schema = false;
            boolean header = false;
            int count = 0;
            while ((line = in.readLine()) != null) {
                if (++count > 10000) throw new IOException("Too many lines in model-files.tsv");
                if (line.isEmpty() || line.charAt(0) == '#') continue;
                String[] columns = line.split("\\t", 4);
                if (!schema && columns.length == 2 && "schema".equals(columns[0]) && "1".equals(columns[1])) { schema = true; continue; }
                if (!header && columns.length == 4 && "logical_name".equals(columns[0])) { header = true; continue; }
                if (!schema || !header || columns.length != 4 || !isCheckpointShard(columns[0]))
                    throw new IOException("Invalid row in model-files.tsv");
                long size;
                try { size = Long.parseLong(columns[2]); }
                catch (NumberFormatException e) { throw new IOException("Invalid size in model-files.tsv", e); }
                if (size < 0 || columns[1].length() != 64 || !columns[1].matches("[0-9a-fA-F]{64}")
                        || !new File(columns[3]).isAbsolute()) throw new IOException("Invalid mapping in model-files.tsv");
                if (out.put(columns[0], new Mapping(columns[1], size, new File(columns[3]))) != null)
                    throw new IOException("Duplicate logical filename in model-files.tsv");
            }
            if (!schema || !header) throw new IOException("Missing header in model-files.tsv");
        }
        return out;
    }

    static void writeMapFromManifest(File modelDir, ModelDownloader.Manifest manifest) throws IOException {
        if (!isQwenDir(modelDir)) return;
        Map<String, Mapping> old = readMap(modelDir);
        Map<String, Mapping> files = new HashMap<>();
        for (ModelDownloader.ManifestFile f : manifest.files) {
            if (!isCheckpointShard(f.path)) continue;
            Mapping existing = old.get(f.path);
            if (existing != null && existing.sha256.equals(f.sha256) && existing.size == f.size
                    && existing.file.isFile() && existing.file.length() == f.size) {
                files.put(f.path, existing);
                continue;
            }
            File target = defaultTarget(modelDir, f);
            if (!target.isFile() || target.length() != f.size)
                throw new IOException("Cannot publish an incomplete model map: " + f.path);
            files.put(f.path, new Mapping(f.sha256, f.size, target));
        }
        writeMap(modelDir, files);
        java.nio.file.Files.deleteIfExists(new File(modelDir, PENDING).toPath());
    }

    static boolean hasLegacyQwenShards(Context context) {
        for (ModelSpec spec : new ModelSpec[]{ModelSpec.QWEN4, ModelSpec.QWEN4_ADDED}) {
            File dir = spec.dir(context);
            if (dir == null) continue;
            File[] files = dir.listFiles();
            if (files == null) continue;
            for (File file : files) {
                if (file.isFile() && isCheckpointShard(file.getName())) return true;
            }
        }
        return false;
    }

    static long legacyQwenBytes(Context context) {
        long bytes = 0;
        for (ModelSpec spec : new ModelSpec[]{ModelSpec.QWEN4, ModelSpec.QWEN4_ADDED}) {
            File dir = spec.dir(context);
            File[] files = dir == null ? null : dir.listFiles();
            if (files == null) continue;
            for (File file : files) if (file.isFile() && isCheckpointShard(file.getName())) bytes += file.length();
        }
        return bytes;
    }

    /** Moves the old per-model shard files into the content store and keeps a verified logical map in each folder. */
    static void migrateLegacyQwen(Context context, MigrationProgress progress) throws IOException {
        if (!ModelDownloader.acquireStore()) throw new IOException("Qwen4 storage is busy");
        try { migrateLocked(context, progress); }
        finally { ModelDownloader.releaseStore(); }
    }

    private static void migrateLocked(Context context, MigrationProgress progress) throws IOException {
        List<File> sources = new ArrayList<>();
        long total = 0;
        for (ModelSpec spec : new ModelSpec[]{ModelSpec.QWEN4, ModelSpec.QWEN4_ADDED}) {
            File dir = spec.dir(context);
            File[] files = dir == null ? null : dir.listFiles();
            if (files == null) continue;
            for (File file : files) {
                if (file.isFile() && isCheckpointShard(file.getName())) {
                    sources.add(file);
                    total += file.length();
                }
            }
        }
        long moved = 0;
        for (File source : sources) {
            File modelDir = source.getParentFile();
            long size = source.length();
            String hash = sha256(source);
            File object = objectFile(modelDir, hash, size);
            Map<String, Mapping> map = readMap(modelDir);
            if (object.isFile()) {
                if (object.length() != size || !hash.equals(sha256(object))) {
                    throw new IOException("A stored shard failed verification: " + source.getName());
                }
                map.put(source.getName(), new Mapping(hash, size, object));
                writeMap(modelDir, map);
                if (!source.delete()) throw new IOException("Could not remove the verified old shard " + source.getName());
            } else {
                File parent = object.getParentFile();
                if (!parent.isDirectory() && !parent.mkdirs()) throw new IOException("Could not create the shared model store");
                map.put(source.getName(), new Mapping(hash, size, object));
                // Commit the intent before the same-volume rename so a process death can resume safely.
                writeMap(modelDir, map);
                try {
                    if (!source.renameTo(object)) {
                        copyVerified(source, object, hash);
                        if (!source.delete()) throw new IOException("Shard copied but old file could not be removed: " + source.getName());
                    }
                    if (object.length() != size || !hash.equals(sha256(object))) {
                        throw new IOException("Moved shard failed verification: " + source.getName());
                    }
                } catch (IOException e) {
                    if (source.isFile()) {
                        map.put(source.getName(), new Mapping(hash, size, source));
                        try { writeMap(modelDir, map); }
                        catch (IOException restore) { e.addSuppressed(restore); }
                    }
                    throw e;
                }
            }
            moved += size;
            if (progress != null) progress.update(moved, total, source.getName());
        }
    }

    static long modelStoreBytes(Context context) {
        File root = storeRoot(context);
        return treeBytes(root);
    }

    static File storageDir(Context context) {
        File base = context.getExternalFilesDir(null);
        return base == null ? null : new File(base, STORE_DIR);
    }

    static long orphanBytes(Context context) {
        Set<String> referenced = referencedObjects(context);
        File root = storeRoot(context);
        File[] files = root.listFiles();
        if (files == null) return 0;
        long bytes = 0;
        for (File file : files) if (file.isFile() && isStoredObject(file) && !referenced.contains(canonical(file))) bytes += file.length();
        return bytes;
    }

    static long deleteOrphans(Context context) {
        if (!ModelDownloader.acquireStore()) return 0;
        try { return deleteOrphansLocked(context); }
        finally { ModelDownloader.releaseStore(); }
    }

    private static long deleteOrphansLocked(Context context) {
        Set<String> referenced = referencedObjects(context);
        File root = storeRoot(context);
        File[] files = root.listFiles();
        if (files == null) return 0;
        long bytes = 0;
        for (File file : files) {
            if (file.isFile() && isStoredObject(file) && !referenced.contains(canonical(file))) {
                long size = file.length();
                if (file.delete()) bytes += size;
            }
        }
        return bytes;
    }

    static long variantOnlyBytes(Context context, ModelSpec keep, ModelSpec remove) {
        try {
            Set<String> retained = identities(ModelDownloader.loadManifest(context, keep));
            long bytes = 0;
            for (ModelDownloader.ManifestFile f : ModelDownloader.loadManifest(context, remove).files) {
                if (!isCheckpointShard(f.path) || retained.contains(identity(f))) continue;
                File candidate = target(context, remove, f);
                if (canDeleteObjectForVariant(context, remove, f, candidate)) {
                    if (candidate.isFile()) bytes += candidate.length();
                    File part = new File(candidate.getPath() + ".part");
                    if (part.isFile()) bytes += part.length();
                }
            }
            return bytes;
        } catch (Exception ignored) {
            return 0;
        }
    }

    static long deleteVariantOnlyFiles(Context context, ModelSpec keep, ModelSpec remove) {
        if (!ModelDownloader.acquireStore()) return 0;
        try { return deleteVariantLocked(context, keep, remove); }
        finally { ModelDownloader.releaseStore(); }
    }

    private static long deleteVariantLocked(Context context, ModelSpec keep, ModelSpec remove) {
        try {
            Set<String> retained = identities(ModelDownloader.loadManifest(context, keep));
            File dir = remove.dir(context);
            Map<String, Mapping> map = readMap(dir);
            long bytes = 0;
            for (ModelDownloader.ManifestFile f : ModelDownloader.loadManifest(context, remove).files) {
                if (!isCheckpointShard(f.path) || retained.contains(identity(f))) continue;
                File candidate = target(context, remove, f);
                if (!canDeleteObjectForVariant(context, remove, f, candidate)) continue;
                if (candidate.isFile()) {
                    long size = candidate.length();
                    if (!candidate.delete()) continue;
                    bytes += size;
                    Mapping row = map.get(f.path);
                    if (row != null && canonical(candidate).equals(canonical(row.file))) map.remove(f.path);
                }
                File part = new File(candidate.getPath() + ".part");
                if (part.isFile()) {
                    long partSize = part.length();
                    if (part.delete()) bytes += partSize;
                }
            }
            writeMap(dir, map);
            return bytes;
        } catch (Exception ignored) {
            return 0;
        }
    }

    static long storageTotal(Context context) {
        File base = context.getExternalFilesDir(null);
        if (base == null) return 0;
        return new android.os.StatFs(base.getAbsolutePath()).getTotalBytes();
    }

    static long storageFree(Context context) {
        File base = context.getExternalFilesDir(null);
        if (base == null) return 0;
        return new android.os.StatFs(base.getAbsolutePath()).getAvailableBytes();
    }

    static long appModelBytes(Context context) {
        Set<String> seen = new HashSet<>();
        long bytes = modelStoreBytes(context);
        for (ModelSpec spec : ModelSpec.all()) {
            File dir = spec.dir(context);
            if (dir == null) continue;
            File[] files = dir.listFiles();
            if (files == null) continue;
            for (File f : files) {
                if (!f.isFile()) continue;
                if (isCheckpointShard(f.getName()) && usesSharedStore(spec)) {
                    try {
                        File mapped = resolveNamedFile(dir, f.getName());
                        if (!canonical(mapped).equals(canonical(f))) continue;
                    } catch (IOException ignored) { }
                }
                String key = canonical(f);
                if (seen.add(key)) bytes += f.length();
            }
        }
        for (ModelSpec spec : new ModelSpec[]{ModelSpec.QWEN4, ModelSpec.QWEN4_ADDED}) {
            File dir = spec.dir(context);
            if (dir == null) continue;
            try {
                for (Mapping mapped : readMap(dir).values()) {
                    if (!isWithinStore(context, mapped.file) && mapped.file.isFile()) {
                        String key = canonical(mapped.file);
                        if (seen.add(key)) bytes += mapped.file.length();
                    }
                }
            } catch (IOException ignored) { }
        }
        return bytes;
    }

    // A user mapping grants read access. Only the exact managed object or legacy
    // shard and its temporary sibling belong to variant cleanup.
    static boolean managedTarget(File dir, ModelDownloader.ManifestFile f, File candidate) throws IOException {
        File object = objectFile(dir, f.sha256, f.size);
        File legacy = new File(dir, f.path);
        if (!candidate.equals(object) && !candidate.equals(legacy)) return false;
        File actual = candidate.getCanonicalFile();
        File base = dir.getParentFile().getCanonicalFile();
        return actual.equals(new File(new File(base, STORE_DIR), object.getName()))
                || actual.equals(new File(new File(base, dir.getName()), legacy.getName()));
    }

    private static boolean canDeleteObjectForVariant(Context context, ModelSpec remove,
                                                     ModelDownloader.ManifestFile f, File candidate) {
        try {
            if (!managedTarget(remove.dir(context), f, candidate)) return false;
        } catch (IOException e) {
            return false;
        }
        String path = canonical(candidate);
        for (ModelSpec spec : new ModelSpec[]{ModelSpec.QWEN4, ModelSpec.QWEN4_ADDED}) {
            File dir = spec.dir(context);
            if (dir == null) continue;
            try {
                if (spec == remove) continue;
                Set<String> refs = references(dir);
                if (refs.contains(path) || refs.contains(canonical(part(candidate)))) return false;
            } catch (IOException ignored) {
                return false;
            }
        }
        return true;
    }

    private static Set<String> referencedObjects(Context context) {
        Set<String> out = new HashSet<>();
        for (ModelSpec spec : new ModelSpec[]{ModelSpec.QWEN4, ModelSpec.QWEN4_ADDED}) {
            File dir = spec.dir(context);
            if (dir == null) continue;
            try {
                out.addAll(references(dir));
            } catch (IOException ignored) {
                // An unreadable map is treated as no GC authority: preserve all store files.
                File root = storeRoot(context);
                File[] all = root.listFiles();
                if (all != null) for (File f : all) if (f.isFile()) out.add(canonical(f));
            }
        }
        return out;
    }

    private static boolean isWithinStore(Context context, File file) {
        String root = canonical(storeRoot(context)) + File.separator;
        return canonical(file).startsWith(root);
    }

    private static boolean isStoredObject(File file) {
        String name = file.getName();
        int dash = name.indexOf('-');
        if (dash != 64 || name.length() <= dash + 1) return false;
        for (int i = 0; i < dash; i++) if (Character.digit(name.charAt(i), 16) < 0) return false;
        try { return Long.parseLong(name.substring(dash + 1)) >= 0; }
        catch (NumberFormatException e) { return false; }
    }

    private static Set<String> identities(ModelDownloader.Manifest manifest) {
        Set<String> out = new HashSet<>();
        for (ModelDownloader.ManifestFile f : manifest.files) out.add(identity(f));
        return out;
    }

    private static String identity(ModelDownloader.ManifestFile f) {
        return f.sha256.toLowerCase(java.util.Locale.ROOT) + ":" + f.size;
    }

    private static File storeRoot(Context context) {
        return storageDir(context);
    }

    private static boolean isQwenDir(File dir) {
        return dir != null && ("model".equals(dir.getName()) || "model-listed".equals(dir.getName()));
    }

    private static long treeBytes(File root) {
        if (root == null || !root.exists()) return 0;
        if (root.isFile()) return root.length();
        long bytes = 0;
        File[] files = root.listFiles();
        if (files != null) for (File file : files) bytes += treeBytes(file);
        return bytes;
    }

    private static String canonical(File file) {
        try { return file.getCanonicalPath(); } catch (IOException ignored) { return file.getAbsolutePath(); }
    }

    private static String sha256(File file) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[1024 * 1024];
            try (InputStream in = new FileInputStream(file)) {
                int n;
                while ((n = in.read(buffer)) != -1) digest.update(buffer, 0, n);
            }
            return ModelCheck.hex(digest.digest());
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IOException("SHA-256 is unavailable", impossible);
        }
    }

    private static void copyVerified(File source, File destination, String expectedHash) throws IOException {
        File part = new File(destination.getPath() + ".part");
        byte[] buffer = new byte[1024 * 1024];
        try {
            try (InputStream in = new FileInputStream(source); OutputStream out = new FileOutputStream(part)) {
                int n;
                while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
                out.flush();
                ((FileOutputStream) out).getFD().sync();
            }
            if (!expectedHash.equals(sha256(part)) || part.length() != source.length()) {
                throw new IOException("Copied shard failed SHA-256 verification");
            }
            if (!part.renameTo(destination)) throw new IOException("Could not place shard in managed storage");
        } catch (IOException e) {
            if (part.exists()) part.delete();
            throw e;
        }
    }
}
