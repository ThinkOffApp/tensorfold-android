// One bit per expert. Only a demand for the same resident copy earns credit.
const std = @import("std");
pub const Stats = struct {
    pending: std.StaticBitSet(41*256) = .empty,
    issued: u64 = 0,
    consumed: u64 = 0,
    discarded: u64 = 0,

    pub fn issue(self: *Stats, key: usize) void {
        self.pending.set(key);
        self.issued += 1;
    }
    pub fn retire(self: *Stats, key: usize, used: bool) void {
        if (!self.pending.isSet(key)) return;
        self.pending.unset(key);
        if (used) self.consumed += 1 else self.discarded += 1;
    }
};
test "prefetch credit stops at eviction and request boundary" {
    var s: Stats = .{};
    s.issue(42);
    s.issue(10239);
    s.retire(42, false);
    s.retire(42, true);
    s.issue(42);
    s.retire(42, true);
    s.retire(42, true);
    try std.testing.expect(s.consumed == 1 and s.discarded == 1 and s.pending.count() == 1 and s.issued == 3);
}
