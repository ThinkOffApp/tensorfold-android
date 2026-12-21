package com.thinkoff.tensorfold;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * The Drive API v3 calls, read-only, straight from the phone to Google. Runs off the main thread. Only the search
 * words and a file id are sent. What the model sees is shaped by DriveCore.
 */
final class DriveApi {
    private DriveApi() {}

    /** files.list: up to MAX_FILES files, by relevance with words, else the newest. */
    static List<DriveCore.File> search(String token, String words) throws GoogleHttp.Failure {
        String order = DriveCore.orderBy(words);
        String url = DriveCore.API + "/files?q=" + GoogleHttp.enc(DriveCore.listQuery(words)) + "&pageSize=" + DriveCore.MAX_FILES
                + "&spaces=drive&fields=" + GoogleHttp.enc("files(id,name,mimeType,modifiedTime)")
                + (order == null ? "" : "&orderBy=" + GoogleHttp.enc(order));
        List<DriveCore.File> out = new ArrayList<>();
        try {
            JSONArray files = new JSONObject(GoogleHttp.get(token, url)).optJSONArray("files");
            for (int i = 0; files != null && i < files.length() && out.size() < DriveCore.MAX_FILES; i++) {
                DriveCore.File f = file(files.getJSONObject(i));
                if (f != null) out.add(f);
            }
        } catch (JSONException e) {
            throw new GoogleHttp.Failure(GoogleText.BAD);
        }
        return out;
    }

    /** files.get: the name, type and date of one file. */
    static DriveCore.File metadata(String token, String id) throws GoogleHttp.Failure {
        try {
            DriveCore.File f = file(new JSONObject(GoogleHttp.get(token, DriveCore.API + "/files/" + id
                    + "?supportsAllDrives=true&fields=" + GoogleHttp.enc("id,name,mimeType,modifiedTime"))));
            if (f == null) throw new GoogleHttp.Failure(GoogleText.BAD);
            return f;
        } catch (JSONException e) {
            throw new GoogleHttp.Failure(GoogleText.BAD);
        }
    }

    /** The file's text, at most MAX_TEXT_BYTES (DriveCore.capText); null when its type can't be read as text. */
    static DriveCore.Text read(String token, DriveCore.File f) throws GoogleHttp.Failure {
        String as = DriveCore.exportAs(f.mimeType);
        if (as == null) return null;
        String url = as.isEmpty() ? DriveCore.API + "/files/" + f.id + "?alt=media&supportsAllDrives=true"
                : DriveCore.API + "/files/" + f.id + "/export?mimeType=" + GoogleHttp.enc(as);
        ByteArrayOutputStream b = GoogleHttp.getCapped(token, url, DriveCore.MAX_TEXT_BYTES);
        return DriveCore.capText(b.toByteArray(), b.size(), DriveCore.MAX_TEXT_BYTES);
    }

    /** The account's address (Drive's about.user). Shown in Settings only, never logged. */
    static String email(String token) throws GoogleHttp.Failure {
        try {
            JSONObject user = new JSONObject(GoogleHttp.get(token, DriveCore.API + "/about?fields=" + GoogleHttp.enc("user(emailAddress)")))
                    .optJSONObject("user");
            String email = user == null ? "" : user.optString("emailAddress");
            if (email.isEmpty()) throw new GoogleHttp.Failure(GoogleText.BAD);
            return email;
        } catch (JSONException e) {
            throw new GoogleHttp.Failure(GoogleText.BAD);
        }
    }

    private static DriveCore.File file(JSONObject o) {
        return DriveCore.file(o.optString("id"), o.optString("name"), o.optString("mimeType"), o.optString("modifiedTime"));
    }
}
