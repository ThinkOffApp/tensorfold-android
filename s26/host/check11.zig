const std = @import("std");
const cp = @import("chat_prompt.zig");
const a = std.heap.c_allocator;
pub fn main() !void {
    var threaded = std.Io.Threaded.init(a, .{});
    defer threaded.deinit();
    const io = threaded.io();
    var t = try @import("tokenizer").loadTokenizer(io, a, ".");
    defer t.deinit();
    var rows = std.mem.tokenizeScalar(u8, @embedFile("matrix11.jsonl"), '\n');
    var prefix: [240]u32 = undefined;
    var i: usize = 0;
    var common: usize = 0;
    while (rows.next()) |data| : (i+=1) {
        var msg=try cp.renderMessages(a,io,".",data);
        defer msg.deinit(a);
        const ids=try t.encodeMasked(a,msg.s,msg.spans);
        defer a.free(ids);
        const cut:usize=@intCast((try std.json.parseFromSliceLeaky(std.json.Value,a,data,.{})).array.items[0].object.get("cut").?.integer);
        if (ids.len>240 or ids.len<=cut) return error.InvalidLength;
        if(i%24==0){
            @memcpy(prefix[0..ids.len],ids);
            common=ids.len;
        }
        common=@min(common,ids.len);
        for (0..common) |k| if(ids[k]!=prefix[k]){
            common=k;
            break;
        };
        if(common<cut)return error.InvalidPrefix;
        std.debug.print("{d} ",.{ids.len-cut});
        if(i%24==23)std.debug.print("prefix {d}\n",.{common});
    }
    if(i!=168)return error.InvalidSize;
}
