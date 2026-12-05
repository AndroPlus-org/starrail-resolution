package io.rikka.starrailresolution.core;

/**
 * Selects the language of messages produced outside Android resources.
 *
 * <p>The privileged file worker runs through app_process or a Shizuku
 * UserService without an application Context, so it cannot load localized
 * resources. The UI passes its language tag to the worker, which selects
 * the matching literal here. Chinese remains the default language, so
 * output does not depend on the JVM locale until a caller selects one.
 */
public final class Text {
    public static final String JAPANESE="ja";
    private static volatile boolean japanese;

    private Text() { }

    /** Returns the language tag that the privileged worker should use. */
    public static String language() {return japanese?JAPANESE:"zh";}

    /** Sets the worker language; unknown or missing tags select Chinese. */
    public static void setLanguage(String tag) {japanese=isJapanese(tag);}

    public static boolean isJapanese(String tag) {
        return tag!=null && (tag.equals(JAPANESE) || tag.startsWith(JAPANESE+"-") || tag.startsWith(JAPANESE+"_"));
    }

    /** Selects the Chinese or Japanese form of one message. */
    public static String t(String chinese,String japaneseText) {return japanese?japaneseText:chinese;}
}
