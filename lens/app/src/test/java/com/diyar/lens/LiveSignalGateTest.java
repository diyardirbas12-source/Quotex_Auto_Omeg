package com.diyar.lens;

import org.junit.Test;
import static org.junit.Assert.*;

public class LiveSignalGateTest {
    @Test public void notifiesOnceForEachConfirmedDirectionChange() {
        LiveSignalGate gate=new LiveSignalGate();
        assertTrue(gate.shouldNotify("UP",1000));
        assertFalse(gate.shouldNotify("UP",1200));
        assertTrue(gate.shouldNotify("DOWN",7000));
        assertFalse(gate.shouldNotify("DOWN",8000));
    }

    @Test public void oppositeDirectionWaitsForCooldownThenAlertsIfStillPresent() {
        LiveSignalGate gate=new LiveSignalGate();
        assertTrue(gate.shouldNotify("UP",1000));
        assertFalse(gate.shouldNotify("DOWN",2000));
        assertTrue(gate.shouldNotify("DOWN",6100));
    }

    @Test public void ignoresWaitAndUnknownStates() {
        LiveSignalGate gate=new LiveSignalGate();
        assertFalse(gate.shouldNotify("WAIT",1000));
        assertFalse(gate.shouldNotify("SIDEWAYS",1000));
        assertTrue(gate.shouldNotify("UP",1000));
    }
}
