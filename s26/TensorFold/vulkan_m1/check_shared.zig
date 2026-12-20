const std = @import("std");
const State = @import("labstate.zig").State;
const Buf = struct { ptr: [*]u8, len: usize };
const Layer = struct { b_state: ?Buf, b_conv: ?Buf, lab_k: ?Buf, lab_v: ?Buf };
const Engine = struct {
    has_mtp: bool = true,
    NKV: usize = 1,
    HD: usize = 1,
    layers: [1]Layer,
    b_ple_tail: Buf,
    mtp: ?struct { kc: Buf, vc: Buf, b_saved_h: Buf },
    ec: struct { stage_count: usize = 0 } = .{},
    pos: u32 = 576,
    mtp_pos: u32 = 576,
    cur_bank: u32 = 1,
    ple_tail_toks: [2]u32 = .{ 7, 8 },
    stepped_len: u32 = 576,
    stepped_ids: [4096]u32 = @splat(11),
    pub fn reset(_: *@This()) void {
        unreachable;
    }
};

test "restore active bank, full attention and MTP beyond decision limit" {
    var storage: [8][1200]u8 = undefined;
    var buffers: [8]Buf = undefined;
    for (&storage, 0..) |*b, i| {
        @memset(b, @intCast(i + 1));
        buffers[i] = .{ .ptr = b, .len = b.len };
    }
    var engine = Engine{
        .layers = .{.{ .b_state = buffers[0], .b_conv = buffers[1], .lab_k = buffers[2], .lab_v = buffers[3] }},
        .b_ple_tail = buffers[4],
        .mtp = .{ .kc = buffers[5], .vc = buffers[6], .b_saved_h = buffers[7] },
    };
    var state = State{ .full = true };
    defer state.free();
    try state.save(&engine);
    engine.stepped_ids[200] = 5;
    try std.testing.expect(!state.matches(engine.stepped_ids[0..576]));
    for (&storage) |*b| @memset(b, 0);
    engine.pos = 0;
    engine.mtp_pos = 0;
    engine.cur_bank = 0;
    engine.ec.stage_count = 4;
    state.restore(&engine);
    try std.testing.expect(engine.pos == 576 and engine.mtp_pos == 576 and engine.cur_bank == 1 and engine.ec.stage_count == 0);
    try std.testing.expect(state.matches(engine.stepped_ids[0..576]));
    for (&storage, 0..) |*b, i| {
        try std.testing.expect(b[1151] == i + 1);
        if (i == 0 or i == 1 or i == 4) try std.testing.expect(b[0] == 0);
        if (i == 2 or i == 3 or i == 5 or i == 6) try std.testing.expect(b[1152] == 0);
    }
}
