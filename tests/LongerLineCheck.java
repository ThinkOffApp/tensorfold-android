package com.thinkoff.tensorfold;
public class LongerLineCheck {
    static int f = 0;
    static void eq(String a, String b) { if (!a.equals(b)) { f++; System.out.println("FAIL " + a + " != " + b); } }
    public static void main(String[] x) {
        eq(FaceLinkCore.longerPersonLine("your environment", "what is your environment"), "what is your environment");
        eq(FaceLinkCore.longerPersonLine("what is your environment", "your environment"), "what is your environment");
        eq(FaceLinkCore.longerPersonLine("hello there", "hi you"), "hello there");
        eq(FaceLinkCore.longerPersonLine("", "something"), "something");
        eq(FaceLinkCore.longerPersonLine("  a  b ", "c"), "  a  b ");
        System.out.println(f == 0 ? "LongerLineCheck: 5 checks passed" : "LongerLineCheck: " + f + " failed");
    }
}
