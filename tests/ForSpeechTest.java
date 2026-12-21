package com.thinkoff.tensorfold;
/** FaceWorkCore.forSpeech: no code is read aloud (S26, 18 Dec 2026). */
public class ForSpeechTest {
    static int n = 0, f = 0;
    static void eq(String got, String want, String what) { n++; if (!got.equals(want)) { f++; System.out.println("FAIL " + what + ": [" + got + "]"); } }
    public static void main(String[] a) {
        String plain = "Quantum gravity tries to join general relativity with quantum mechanics. If you like, ask Fold8 about loops.";
        eq(FaceWorkCore.forSpeech(plain), plain, "plain answer unchanged");
        eq(FaceWorkCore.forSpeech("Sure. Here is a loop:\nfor i in range(10):\n    print(i)"), FaceWorkCore.CODE_INSTEAD, "python lines");
        eq(FaceWorkCore.forSpeech("Here is the code: def area(r): return 3.14 * r * r"), FaceWorkCore.CODE_INSTEAD, "inline def");
        eq(FaceWorkCore.forSpeech("```js\nconsole.log('hi');\n```"), FaceWorkCore.CODE_INSTEAD, "fenced only");
        eq(FaceWorkCore.forSpeech("function add(a, b) { return a + b; }"), FaceWorkCore.CODE_INSTEAD, "js one line");
        eq(FaceWorkCore.forSpeech("<html><body>Hi</body></html>"), FaceWorkCore.CODE_INSTEAD, "html");
        String mixed = "A black hole is where gravity is so strong that light cannot escape, and we still lack a quantum theory of it.\n```python\nx = 1\n```";
        eq(FaceWorkCore.forSpeech(mixed), "A black hole is where gravity is so strong that light cannot escape, and we still lack a quantum theory of it.", "long text kept, code dropped");
        eq(FaceWorkCore.forSpeech("Use the `print` function to show text."), "Use the print function to show text.", "backticks dropped, words kept");
        eq(FaceWorkCore.forSpeech("If gravity is quantized, then space itself comes in small pieces."), "If gravity is quantized, then space itself comes in small pieces.", "sentence starting with If");
        eq(FaceWorkCore.forSpeech("For me, the best guess is string theory, but loops are simpler."), "For me, the best guess is string theory, but loops are simpler.", "sentence starting with For");
        eq(FaceWorkCore.forSpeech(""), "", "empty");
        System.out.println(f == 0 ? "ForSpeechTest: " + n + " checks passed" : "ForSpeechTest: " + f + " of " + n + " failed");
    }
}
