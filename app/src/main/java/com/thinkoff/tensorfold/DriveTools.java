package com.thinkoff.tensorfold;

import android.content.Context;
import android.util.Log;

/**
 * drive_search and drive_read for the model. Network: run off the main thread (ChatActivity's web-call thread).
 * The log gets counts and outcomes only: never a file name, the words or an address.
 */
final class DriveTools {
    private DriveTools() {}

    /** Google Drive is offered to the model: connected, and Premium is active (it is a Premium feature). */
    static boolean usable(Context c) {
        return GoogleDrive.connected(c) && BridgeAccess.open(c);
    }

    static AgentTools.Result run(Context c, AgentTools.Call call) {
        if (!GoogleDrive.connected(c)) return failed(GoogleText.notConnected(DriveCore.TITLE));
        if (!BridgeAccess.open(c)) return failed(GoogleText.premium(DriveCore.TITLE));
        try {
            return once(c, call, false);
        } catch (GoogleHttp.Failure f) {
            if (f.kind != GoogleText.UNAUTHORIZED) return failed(f);
            try {
                return once(c, call, true);
            } catch (GoogleHttp.Failure again) {
                return failed(again);
            }
        }
    }

    private static AgentTools.Result once(Context c, AgentTools.Call call, boolean fresh) throws GoogleHttp.Failure {
        if ("drive_read".equals(call.name)) {
            String id = DriveCore.fileId(call.args.get("id"));
            if (id == null) return AgentTools.Result.refused("the file id is empty");
            String token = token(c, fresh);
            DriveCore.File f = DriveApi.metadata(token, id);
            DriveCore.Text t = DriveApi.read(token, f);
            if (t == null) {
                Log.i("TensorFold", "drive: read, not text");
                return new AgentTools.Result(DriveCore.cannotRead(f), DriveCore.shownRead(f.name, false), true);
            }
            Log.i("TensorFold", "drive: read " + t.text.length() / 1024 + " K chars" + (t.cut ? ", cut at the cap" : ""));
            return new AgentTools.Result(DriveCore.formatRead(f, t), DriveCore.shownRead(f.name, true), true);
        }
        String q = DriveCore.query(CalendarCore.words(call.args));
        String token = token(c, fresh);
        java.util.List<DriveCore.File> files = DriveApi.search(token, q);
        Log.i("TensorFold", "drive: " + files.size() + " files");
        return new AgentTools.Result(DriveCore.formatSearch(q, files), DriveCore.shownSearch(files.size(), q), true);
    }

    private static String token(Context c, boolean fresh) throws GoogleHttp.Failure {
        String token = GoogleDrive.token(c, fresh);
        if (token == null) throw new GoogleHttp.Failure(GoogleText.UNAUTHORIZED);
        return token;
    }

    private static AgentTools.Result failed(GoogleHttp.Failure f) {
        Log.i("TensorFold", "drive: failed (kind " + f.kind + ")");
        return failed(GoogleText.reason(f.kind, DriveCore.TITLE));
    }

    private static AgentTools.Result failed(String reason) {
        return new AgentTools.Result(GoogleText.forModel(reason), GoogleText.shown(DriveCore.ICON, reason), true);
    }
}
