package io.rikka.starrailresolution.core;

import java.io.File;
import java.io.IOException;

/** Closed set of game installations accepted by privileged file operations. */
public enum GameTarget {
    INTERNATIONAL("com.HoYoverse.hkrpgoversea","国际服","国際版","Global"),
    CHINA("com.miHoYo.hkrpg","国服","中国版","China"),
    BILIBILI("com.miHoYo.hkrpg.bilibili","B服","bilibili版","Bilibili");

    public final String packageName,label;
    private final String japaneseLabel,englishLabel;
    GameTarget(String packageName,String label,String japaneseLabel,String englishLabel) {
        this.packageName=packageName;this.label=label;this.japaneseLabel=japaneseLabel;this.englishLabel=englishLabel;
    }

    /** The label in the language selected through {@link Text}. */
    public String displayName() {return Text.t(label,japaneseLabel,englishLabel);}

    public static GameTarget forPackage(String packageName) throws IOException {
        for(GameTarget target:values()) if(target.packageName.equals(packageName)) return target;
        throw new IOException(Text.t("未识别的游戏包名：","認識できないゲームのパッケージ名：","Unrecognized game package name: ")+packageName);
    }

    public File resourceDirectory() {
        return new File("/sdcard/Android/data/"+packageName+"/files/DesignData/Android");
    }

    public File backupDirectory() {
        File root=new File("/sdcard/Download/StarRailResolution");
        // Keep the historical international namespace so existing originals
        // and undo journals remain usable. Country and channel variants get
        // independent journals even when they ship identical resource hashes.
        // In particular, Bilibili must never reuse the official China build's
        // baseline or undo history merely because their resource bytes match.
        return this==INTERNATIONAL?root:new File(root,packageName);
    }

    public File graphicsPreferences() {
        return new File("/data/user/0/"+packageName+"/shared_prefs/"+packageName+".v2.playerprefs.xml");
    }
}
