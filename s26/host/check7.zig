const std = @import("std");
const cp = @import("chat_prompt.zig");
const a = std.heap.c_allocator;
fn encode(t: *const @import("tokenizer").Tokenizer, io: std.Io, json: []const u8) ![]u32 {
    var result = try cp.renderMessages(a, io, ".", json);
    defer result.deinit(a);
    if (std.mem.indexOf(u8, json, "lab_tools") != null and (std.mem.indexOf(u8, result.s, "<tools>\n{") == null or std.mem.indexOf(u8, result.s, "mcp_time") == null)) return error.NoSchema;
    return t.encodeMasked(a, result.s, result.spans);
}
pub fn main() !void {
    var threaded = std.Io.Threaded.init(a, .{});
    defer threaded.deinit();
    const io = threaded.io();
    var t = try @import("tokenizer").loadTokenizer(io, a, ".");
    defer t.deinit();
    const ids = try encode(&t, io, @embedFile("choice.json"));
    defer a.free(ids);
    const other = try encode(&t, io, @embedFile("other.json"));
    defer a.free(other);
    var rows = std.mem.splitScalar(u8, @embedFile("matrix7.jsonl"), '\n');
    while (rows.next()) |data| {
        const test_ids = try encode(&t, io, data);
        defer a.free(test_ids);
        if (test_ids.len > 240 or !std.mem.eql(u32, ids[0..58], test_ids[0..58])) return error.InvalidMatrix;
        std.debug.print("suffix {d} ", .{test_ids.len-58});
    }
    const tools = try encode(&t, io, @embedFile("tools.json"));
    defer a.free(tools);
    if (!std.mem.eql(u32, ids[0..58], other[0..58]) or ids[58] == other[58]) return error.BadCut;
    const first = try encode(&t, io, @embedFile("chat.json"));
    defer a.free(first);
    const next = try encode(&t, io, @embedFile("continued.json"));
    defer a.free(next);
    if (!std.mem.eql(u32, first, next[0..first.len])) return error.BadChat;
    std.debug.print("PASS: common 58, tails {d}/{d}, schema {d}, chat {d}->{d} tokens\n", .{ ids.len - 58, other.len - 58, tools.len, first.len, next.len });
}
