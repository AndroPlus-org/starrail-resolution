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
    public static final String CHINESE="zh",JAPANESE="ja",ENGLISH="en";
    private static volatile String language=CHINESE;

    private Text() { }

    /** Returns the language tag that the privileged worker should use. */
    public static String language() {return language;}

    /** Sets the worker language; unknown or missing tags select Chinese. */
    public static void setLanguage(String tag) {language=normalize(tag);}

    /** Maps a language tag such as ja-JP or en_US to a supported language. */
    public static String normalize(String tag) {
        if(matches(tag,JAPANESE)) return JAPANESE;
        if(matches(tag,ENGLISH)) return ENGLISH;
        return CHINESE;
    }

    private static boolean matches(String tag,String language) {
        return tag!=null && (tag.equals(language) || tag.startsWith(language+"-") || tag.startsWith(language+"_"));
    }

    /** Selects the Chinese, Japanese or English form of one message. */
    public static String t(String chinese,String japanese,String english) {
        switch(language) {
            case JAPANESE: return japanese;
            case ENGLISH: return english;
            default: return chinese;
        }
    }
}
