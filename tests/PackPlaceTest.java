package com.thinkoff.tensorfold;

/** Where the packed experts go: internal storage, unless only the old file is there and it cannot be made again. */
public final class PackPlaceTest {
    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }

    public static void main(String[] a) throws Exception {
        long room = EngineSetup.PACK_FREE_BYTES, none = 0;
        check(EngineSetup.packInside(true, false, none), "already inside, phone full");
        check(EngineSetup.packInside(true, true, none), "inside wins over the old file");
        check(EngineSetup.packInside(false, false, room), "new phone");
        check(EngineSetup.packInside(false, true, room), "old file, room for a new one");
        check(!EngineSetup.packInside(false, true, room - 1), "old file and no room: keep using it");
        long whole = 10360983552L;
        check(EngineSetup.oldPackDone(true, whole, whole), "the new file is whole: the old one can go");
        check(!EngineSetup.oldPackDone(true, whole / 2, whole), "half a new file: keep the old one");
        check(!EngineSetup.oldPackDone(true, 0, whole), "no new file: keep the old one");
        check(!EngineSetup.oldPackDone(true, whole, 0), "no old file: nothing to delete");
        check(!EngineSetup.oldPackDone(false, whole, whole), "whole, but the engine gave it up: keep the old one");
        java.io.File f = java.io.File.createTempFile("pack", ".bin");
        try {
            check(!EngineSetup.isOpen(f), "nobody has it open");
            if (new java.io.File("/proc/self/fd").exists()) {   // on the phone; the Mac has no /proc
                try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
                    check(EngineSetup.isOpen(f), "open in this process");
                }
                check(!EngineSetup.isOpen(f), "closed again");
            }
        } finally {
            f.delete();
        }
        System.out.println("PackPlaceTest: passed");
    }
}
