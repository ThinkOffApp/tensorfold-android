package com.thinkoff.tensorfold;

import android.content.Context;

/**
 * Whether the account bridges (Gmail, Google Calendar, Google Drive, Slack, Outlook) may be used. They are free
 * while the app is in testing (Play internal and closed testing, GitHub; a tester, 21 Dec 2026). Set FREE to false
 * before the public Play release: they are Premium there.
 */
final class BridgeAccess {
    private BridgeAccess() {}

    static final boolean FREE = true;

    static boolean open(Context c) {
        return FREE || Premium.active(c);
    }
}
