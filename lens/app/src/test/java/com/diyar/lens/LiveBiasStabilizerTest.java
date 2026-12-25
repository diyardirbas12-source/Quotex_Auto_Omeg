package com.diyar.lens;

import org.junit.Test;
import static org.junit.Assert.*;

public class LiveBiasStabilizerTest {
    private LiveChartBias.Result up() { return new LiveChartBias.Result("UP",70,0.70); }
    private LiveChartBias.Result down() { return new LiveChartBias.Result("DOWN",70,-0.70); }

    @Test public void initialDirectionRequiresThreeConsecutiveFrames() {
        LiveBiasStabilizer stabilizer=new LiveBiasStabilizer();
        assertEquals("WAIT",stabilizer.update(up()).direction);
        assertEquals("WAIT",stabilizer.update(up()).direction);
        assertEquals("UP",stabilizer.update(up()).direction);
    }

    @Test public void oppositeDirectionMustPersistThroughSmoothingAndConfirmation() {
        LiveBiasStabilizer stabilizer=new LiveBiasStabilizer();
        stabilizer.update(up()); stabilizer.update(up()); stabilizer.update(up());
        assertEquals("UP",stabilizer.update(down()).direction);
        assertEquals("UP",stabilizer.update(down()).direction);
        assertEquals("UP",stabilizer.update(down()).direction);
        assertEquals("UP",stabilizer.update(down()).direction);
        assertEquals("DOWN",stabilizer.update(down()).direction);
    }

    @Test public void waitOrInvalidInputClearsTheOldDirection() {
        LiveBiasStabilizer stabilizer=new LiveBiasStabilizer();
        stabilizer.update(up()); stabilizer.update(up()); stabilizer.update(up());
        assertEquals("WAIT",stabilizer.update(null).direction);
        assertEquals("WAIT",stabilizer.update(up()).direction);
    }
}
