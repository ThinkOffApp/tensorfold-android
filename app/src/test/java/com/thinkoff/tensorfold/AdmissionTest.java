package com.thinkoff.tensorfold;

import org.junit.Test;
import static org.junit.Assert.*;

public class AdmissionTest {
    @Test public void coldPassReadingsRequireStability() {
        LabMemory.Admission gate=new LabMemory.Admission(true);
        assertFalse(gate.sample(3821,216,false,false));
        assertFalse(gate.sample(3820,216,false,false));
        assertTrue(gate.sample(3820,216,false,false));
        assertEquals(3584,gate.minimum);
        assertEquals(2048,LabMemory.DEFAULT);
    }

    @Test public void interruptionsRestartTheWindow() {
        LabMemory.Admission gate=new LabMemory.Admission(true);
        for(int kind=0;kind<3;kind++){
            assertFalse(gate.sample(3820,216,false,false));
            assertFalse(gate.sample(3820,216,false,false));
            assertFalse(gate.sample(kind==0?3583:3820,216,kind==1,kind==2));
            assertEquals(0,gate.stable);
        }
        assertFalse(gate.sample(3584,216,false,false));
        assertFalse(gate.sample(3584,216,false,false));
        assertTrue(gate.sample(3584,216,false,false));
    }

    @Test public void highThresholdAndUnverifiedDeviceKeepReserve() {
        LabMemory.Admission other=new LabMemory.Admission(false);
        LabMemory.Admission packed=new LabMemory.Admission(true);
        for(int i=0;i<=LabMemory.Admission.WAIT_SECONDS;i++) {
            assertFalse(other.sample(3820,216,false,false));
            assertFalse(packed.sample(3820,700,false,false));
        }
        assertEquals(4248,other.minimum);
        assertEquals(4028,packed.minimum);
        assertTrue(LabMemory.pressured(896,216,false));
        assertTrue(LabMemory.pressured(4000,216,true));
        assertTrue(LabMemory.pressured(1084,700,false));
    }
}
