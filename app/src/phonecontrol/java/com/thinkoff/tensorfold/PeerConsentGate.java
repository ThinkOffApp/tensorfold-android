package com.thinkoff.tensorfold;
/** Excludes all model actions while a local screenshot approval is visible, including actions already in flight. */
final class PeerConsentGate {
 private boolean held;
 private int active;
 synchronized boolean beginAction() { if (held) return false; active++; return true; }
 synchronized void endAction() { if (active <= 0) throw new IllegalStateException("Unbalanced action"); active--; }
 synchronized void hold() { held = true; }
 synchronized boolean held() { return held; }
 synchronized boolean idle() { return active == 0; }
 synchronized void release() { held = false; }
}
