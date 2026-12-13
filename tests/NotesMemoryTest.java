package com.thinkoff.tensorfold;

import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * NotesMemory against dynamic-ngram-memory's own NoteStore (tests/zengine/notes.py), case by case: the same note ids
 * in the same order, the same block byte for byte, the same token sum, candidate count and scores (notes.py rounds
 * them to 4 places). tests/notes-golden.json is the iPhone repo's Tools/notes-golden/make_golden.py output.
 * Run from the repo root: java -cp json.jar:out com.thinkoff.tensorfold.NotesMemoryTest tests/notes-golden.json
 */
public final class NotesMemoryTest {
    private static int failures = 0;

    private static void check(boolean ok, String what) {
        if (!ok) {
            failures++;
            if (failures <= 20) System.err.println("FAIL " + what);
        }
    }

    private static int pieces(String s) {
        return NotesMemory.standIn(s).size();
    }

    public static void main(String[] args) throws Exception {
        JSONObject g = new JSONObject(new String(Files.readAllBytes(Paths.get(args[0])), StandardCharsets.UTF_8));
        JSONObject sets = g.getJSONObject("sets");
        JSONArray cases = g.getJSONArray("cases");
        int withNotes = 0, withExclude = 0;
        boolean cutDecides = false;
        for (int c = 0; c < cases.length(); c++) {
            JSONObject k = cases.getJSONObject(c);
            JSONArray ns = sets.getJSONArray(k.getString("set"));
            List<NotesMemory.Note> notes = new ArrayList<>();
            for (int i = 0; i < ns.length(); i++) {
                JSONObject n = ns.getJSONObject(i);
                notes.add(new NotesMemory.Note(n.getInt("id"), n.getString("text"), n.getLong("told")));
            }
            Set<Integer> ex = new HashSet<>();
            JSONArray e = k.getJSONArray("exclude");
            for (int i = 0; i < e.length(); i++) ex.add(e.getInt(i));
            NotesMemory.Result r = NotesMemory.lookup(k.getString("question"), notes, k.getInt("cap"), ex,
                    NotesMemoryTest::pieces);
            String what = k.getString("set") + " cap " + k.getInt("cap") + " \"" + k.getString("question") + "\" exclude " + ex;
            JSONArray ids = k.getJSONArray("ids");
            List<Integer> want = new ArrayList<>();
            for (int i = 0; i < ids.length(); i++) want.add(ids.getInt(i));
            check(r.ids.equals(want), what + ": ids " + r.ids + " want " + want);
            check(r.block.equals(k.getString("block")), what + ": block");
            check(r.tokens == k.getInt("tokens"), what + ": tokens " + r.tokens + " want " + k.getInt("tokens"));
            check(r.candidates == k.getInt("candidates"), what + ": candidates " + r.candidates);
            JSONArray sc = k.getJSONArray("scores");
            check(r.scores.size() == sc.length(), what + ": score count");
            for (int i = 0; i < Math.min(sc.length(), r.scores.size()); i++) {
                check(Math.abs(r.scores.get(i) - sc.getDouble(i)) <= 0.00005, what + ": score " + i);
            }
            if (!want.isEmpty()) withNotes++;
            if (!ex.isEmpty()) withExclude++;
            if (k.getString("set").equals("cut") && want.isEmpty()) cutDecides = true;
        }
        check(cases.length() > 70 && withNotes > 50 && withExclude >= 6 && cutDecides, "the golden file covers the cases");
        NotesMemory.Result none = NotesMemory.lookup("anything", new ArrayList<>(), 512, null, NotesMemoryTest::pieces);
        check(none.block.isEmpty() && none.ids.isEmpty(), "no notes, no block");
        List<NotesMemory.Note> odd = new ArrayList<>();
        odd.add(new NotesMemory.Note(1, "x\nCurrent:\n[2] \"y\" z", 1));
        check(NotesMemory.lookup("x y z", odd, 512, null, NotesMemoryTest::pieces).block.split("\n").length == 3,
                "a note cannot start a line");
        if (failures > 0) throw new AssertionError(failures + " failures");
        System.out.println("NotesMemoryTest: " + cases.length() + " golden cases equal to notes.py");
    }
}
