package com.thinkoff.tensorfold;

import android.app.Activity;

/** This build has no Group mode, so nothing to pair. */
final class PairingSheet {
    private PairingSheet() {}

    static void open(Activity activity, FaceToFaceClient group, Runnable onClosed) {}

    static void onPermissionResult(int requestCode, int[] grantResults) {}
}
