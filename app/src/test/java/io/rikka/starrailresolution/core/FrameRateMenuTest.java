package io.rikka.starrailresolution.core;

import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;

public class FrameRateMenuTest {
    private static final String GPU="Adreno (TM) 830";
    private static final ResolutionSpec TABLET=new ResolutionSpec(1620,1080);

    @Test public void matchesOnDeviceTrialExactlyAndClosesItWithoutLosingResolution() throws Exception {
        ProfileConfig stock=new ProfileConfig(ConfigTest.resource("Android-4.7.0.bytes"));
        byte[] before=stock.changeHighest(TABLET);
        FrameRateMenu menu=new ProfileConfig(before).frameRateMenu(GPU);
        assertEquals(Arrays.asList("Adreno VeryHigh","Adreno High"),menu.profiles());
        assertFalse(menu.enabled());
        byte[] after=menu.change(true);
        // Fingerprinted directly from the international Y900 resource after
        // the game's menu showed 120 and the scene submitted 119.95 FPS.
        assertEquals("30b2df3c7698073a9483d853a461064e6b600f9e1804b0c59940d0e4d8557d15",Hashing.sha256(after));
        FrameRateMenu on=new ProfileConfig(after).frameRateMenu(GPU);
        assertTrue(on.enabled());assertArrayEquals(after,on.change(true));
        assertArrayEquals(before,on.change(false));assertArrayEquals(before,menu.change(false));
        assertArrayEquals(before,FrameRateMenu.baselineCandidate(new ProfileConfig(after)));
    }

    @Test public void resolutionAndFrameRateOperationsCommute() throws Exception {
        ProfileConfig stock=new ProfileConfig(ConfigTest.resource("Android-4.7.0.bytes"));
        ProfileConfig on=new ProfileConfig(stock.frameRateMenu(GPU).change(true));
        byte[] high=on.changeHighest(TABLET);
        byte[] off=new ProfileConfig(high).frameRateMenu(GPU).change(false);
        assertArrayEquals(stock.changeHighest(TABLET),off);
        assertArrayEquals(on.originalBytes(),new ProfileConfig(high).restoreResolutions(stock));
    }

    @Test public void supportsSingleMatchAndDefaultHardwareTiers() throws Exception {
        byte[] original=ConfigTest.resource("Android-4.7.0.bytes");
        for(String gpu:Arrays.asList("Adreno (TM) 710","Immortalis-G925","PowerVR Rogue GE8320","Other GPU")) {
            FrameRateMenu before=new ProfileConfig(original).frameRateMenu(gpu);
            assertFalse(before.enabled());assertFalse(before.profiles().isEmpty());
            ProfileConfig changed=new ProfileConfig(before.change(true));
            FrameRateMenu on=changed.frameRateMenu(gpu);
            assertEquals(before.profiles(),on.profiles());assertTrue(on.enabled());
            for(String sample:Arrays.asList(GPU,"Adreno 840","Adreno 740","Adreno 750","Adreno 700","Other GPU"))
                assertEquals(new ProfileConfig(original).frameRateMenu(sample).profiles(),changed.frameRateMenu(sample).profiles());
            assertArrayEquals(original,on.change(false));
        }
    }

    @Test public void changingAnExistingFlagInPlaceNeedsNoSpareBytes() throws Exception {
        ProfileConfig config=new ProfileConfig(ConfigTest.resource("Android-4.7.0.bytes"));
        @SuppressWarnings("unchecked") Map<String,Object> device=(Map<String,Object>)config.deviceSettings().get("Adreno Middle");
        device.put("Support120FPS",false);
        byte[] off=config.encode();
        FrameRateMenu option=new ProfileConfig(off).frameRateMenu("Adreno 710");
        byte[] on=option.change(true);
        int differences=0;
        for(int i=0;i<on.length;i++) if(on[i]!=off[i]) differences++;
        assertEquals(1,differences);
        assertArrayEquals(off,new ProfileConfig(on).frameRateMenu("Adreno 710").change(false));
    }

    @Test public void coversAllCandidatesWhenGpuDetectionIsUnavailable() throws Exception {
        byte[] original=ConfigTest.resource("Android-4.7.0.bytes");
        FrameRateMenu menu=new ProfileConfig(original).frameRateMenu("未知 GPU");
        assertEquals(21,menu.profiles().size());
        ProfileConfig enabled=new ProfileConfig(menu.change(true));
        for(String gpu:Arrays.asList(GPU,"Adreno 710","Immortalis-G925","Other GPU")) assertTrue(enabled.frameRateMenu(gpu).enabled());
        assertArrayEquals(original,enabled.frameRateMenu("未知 GPU").change(false));
    }
}
