package com.thinkoff.tensorfold;

import com.sun.net.httpserver.HttpServer;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

public final class ReportAnswerTest {
    private static int n;
    private static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); n++; }

    private static String id(int reason, String note, String dialog) throws Exception {
        return new JSONObject(ReportAnswer.body(reason, "x", note, "v", "m", dialog)).getString("id");
    }

    /** Against a server here: what is said must be true also when the reply is lost. */
    private static void sending() throws Exception {
        InetAddress here = InetAddress.getLoopbackAddress();
        HttpServer server = HttpServer.create(new InetSocketAddress(here, 0), 0);
        String[] got = {""};
        int[] status = {200};
        server.createContext("/", e -> {
            got[0] = new String(e.getRequestBody().readAllBytes(), "UTF-8");
            e.sendResponseHeaders(status[0], -1);
            e.close();
        });
        server.start();
        String address = "http://127.0.0.1:" + server.getAddress().getPort() + "/";
        check(ReportAnswer.send(address, "{\"answer\":\"ä 한\"}") == null && got[0].equals("{\"answer\":\"ä 한\"}"), "sent whole: " + got[0]);
        status[0] = 503;
        check(ReportAnswer.send(address, "{}").equals(ReportAnswer.problem(503)), "refused");
        server.stop(0);
        check(ReportAnswer.send(address, "{}").startsWith("Not sent: no connection"), "nobody there");
        try (ServerSocket mute = new ServerSocket(0, 5, here)) {
            Thread t = new Thread(() -> {
                try (Socket s = mute.accept()) {
                    StringBuilder in = new StringBuilder();
                    while (!in.toString().endsWith("{\"a\":1}")) in.append((char) s.getInputStream().read());
                } catch (java.io.IOException ignored) {
                }
            });
            t.start();
            String line = ReportAnswer.send("http://127.0.0.1:" + mute.getLocalPort() + "/", "{\"a\":1}");
            t.join();
            check(line.startsWith("No answer from localfrontier.app. It may have been sent."), "written, then no reply: " + line);
        }
    }

    public static void main(String[] a) throws Exception {
        JSONObject o = new JSONObject(ReportAnswer.body(0, " A \"bad\" answer\n2 < 3 😄 ", " note ", "0.8 (81)", "Qwen4-35B-A3B", "d"));
        check(o.keySet().equals(Set.of("reason", "answer", "note", "version", "model", "id")), "nothing else is sent: " + o.keySet());
        check(o.getString("answer").equals("A \"bad\" answer\n2 < 3 😄") && o.getString("note").equals("note"), "the words as they were");
        check(o.getString("version").equals("0.8 (81)") && o.getString("model").equals("Qwen4-35B-A3B"), "version and model");
        String[] names = {"offensive", "wrong", "other"};
        check(ReportAnswer.REASONS.length == names.length, "a name for each reason");
        for (int i = 0; i < names.length; i++)
            check(new JSONObject(ReportAnswer.body(i, "x", "", "", "", "d")).getString("reason").equals(names[i]), names[i]);
        o = new JSONObject(ReportAnswer.body(1, "ä".repeat(9000), "n".repeat(1001), "v".repeat(50), "m".repeat(99), "d"));
        check(o.getString("answer").length() == 8000 && o.getString("note").length() == 1000
                && o.getString("version").length() == 40 && o.getString("model").length() == 60, "cut to what the server takes");
        check(new JSONObject(ReportAnswer.body(2, "x", null, null, null, "d")).getString("note").isEmpty(), "no note is an empty one");
        check(ReportAnswer.cut("abc", 3).equals("abc") && ReportAnswer.cut("abcd", 3).equals("abc"), "the limit itself fits");
        check(ReportAnswer.cut("ab😄", 3).equals("ab") && ReportAnswer.cut("a😄b", 3).equals("a😄"), "no half emoji");
        check(ReportAnswer.problem(200) == null, "taken");
        for (int status : new int[]{301, 302, 400, 404, 413, 429})
            check(ReportAnswer.problem(status).startsWith("Not sent"), "not taken: " + status);
        for (int status : new int[]{500, 503, 504})
            check(ReportAnswer.problem(status).contains("may have been sent") && !ReportAnswer.problem(status).contains("Not sent"), "it may have failed after storing it: " + status);
        // The same report twice is one for the server; another reason, note or dialog makes it a new one.
        String id = id(1, "", "d");
        check(id.matches("[0-9a-f-]{36}") && id.equals(id(1, "", "d")), "the same report, the same id: " + id);
        check(!id.equals(id(2, "", "d")) && !id.equals(id(1, "more", "d")) && !id.equals(id(1, "", "e")), "another report, another id");
        for (String s : new String[]{"answer", "reason", "note", "app version", "model", "number"}) check(ReportAnswer.PRIVACY.contains(s), "the dialog names what is sent: " + s);
        check(ReportAnswer.sentWith("0.8 (81)", "MiniCPM5-2B").equals("App version: 0.8 (81)\nModel: MiniCPM5-2B"), "the dialog shows version and model");
        check(ReportAnswer.sentWith("0.8 (81)", "").contains("not known"), "an old answer has no model");
        check(ReportAnswer.model("a name of my own", true).equals("own list") && ReportAnswer.model("MiniCPM5-2B", false).equals("MiniCPM5-2B"), "the user's own name stays here");
        // The model is the one saved with the answer; an older answer has none.
        JSONArray chat = new JSONArray().put(new JSONObject().put("role", "assistant").put("text", "old"));
        check(ReportAnswer.last(new JSONArray()) == null, "an empty chat");
        check(ReportAnswer.last(chat).text.equals("old") && ReportAnswer.last(chat).model.isEmpty(), "saved without a model");
        chat.put(new JSONObject().put("role", "assistant").put("text", " new ").put("model", "MiniCPM5-2B")).put(new JSONObject().put("role", "user").put("text", "q"));
        check(ReportAnswer.last(chat).text.equals("new") && ReportAnswer.last(chat).model.equals("MiniCPM5-2B"), "the newest answer and its model");
        sending();
        System.out.println("ReportAnswerTest: " + n + " checks passed");
    }
}
