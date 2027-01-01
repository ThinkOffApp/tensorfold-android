const std = @import("std");
const cp = @import("chat_prompt.zig");
const a = std.heap.c_allocator;
pub fn main() !void {
    var threaded = std.Io.Threaded.init(a, .{});
    defer threaded.deinit();
    const io = threaded.io();
    var t = try @import("tokenizer").loadTokenizer(io, a, ".");
    defer t.deinit();
    var rows = std.mem.splitScalar(u8, @embedFile("matrix10.jsonl"), '\n');
    const suffix = [_]usize{16,14,14,10,9,9,18,38,9,17,13,23,21,21,15,17};
    var prefix: [2][75]u32 = undefined;
    var i: usize = 0;
    while (rows.next()) |data| : (i+=1) {
        const id = if (i>=96) 7 else i/6;
        const group = id/8;
        const cut:usize=if(group==0) 58 else 75;
        var msg=try cp.renderMessages(a,io,".",data);
        defer msg.deinit(a);
        const ids=try t.encodeMasked(a,msg.s,msg.spans);
        defer a.free(ids);
        if(ids.len!=cut+suffix[id]) return error.InvalidSuffix;
        if(i==0 or i==48) @memcpy(prefix[group][0..cut],ids[0..cut]);
        if(!std.mem.eql(u32,prefix[group][0..cut],ids[0..cut]))return error.InvalidPrefix;
    }
    if(i!=100)return error.InvalidSize;
    std.debug.print("Validated {d} prompts, prefixes and suffixes\n",.{i});
}
