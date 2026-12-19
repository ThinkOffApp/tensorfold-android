const std = @import("std");
pub fn main() !void {
    const a = std.heap.c_allocator;
    var threaded = std.Io.Threaded.init(a, .{});
    defer threaded.deinit();
    var t = try @import("tokenizer").loadTokenizer(threaded.io(), a, ".");
    defer t.deinit();
    const ids = [_]u32{ 248058, 198, 27, 1628, 26343, 4520, 2914, 29, 198, 27, 15704, 28, 41843, 29, 198, 20533, 198, 510, 15704, 29, 198, 510, 1628, 29, 198, 248059 };
    const seq = ids ++ [_]u32{ 248045, 248046 };
    const plain = try t.decode(a, &seq, true);
    defer a.free(plain);
    const tags = try t.decodeForChat(a, &seq, true, true);
    defer a.free(tags);
    const expected = "\n<function=mcp_time>\n<parameter=timezone>\nUTC\n</parameter>\n</function>\n";
    if (!std.mem.eql(u8, plain, expected) or !std.mem.eql(u8, tags, "<tool_call>" ++ expected ++ "</tool_call>")) return error.BadTags;
    std.debug.print("PASS: ordinary decoding unchanged, only tool tags retained in tool mode\n", .{});
}
