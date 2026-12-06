package io.rikka.starrailresolution;

import android.content.Context;
import org.json.JSONObject;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;
import io.rikka.starrailresolution.core.GameTarget;
import io.rikka.starrailresolution.core.Text;

/** Runs only this APK's own file worker in a separate root process. */
final class RootGateway implements PrivilegedGateway {
    private final String apk;
    private final GameTarget game;
    RootGateway(Context context) {this(context,GameTarget.INTERNATIONAL);}
    RootGateway(Context context,GameTarget game) {apk=context.getApplicationInfo().sourceDir;this.game=game;}

    @Override public JSONObject execute(String action,Integer width) throws Exception {
        if(!PrivilegedGateway.isUserAction(action)) throw new IOException(Text.t("未知操作","不明な操作です","Unknown operation"));
        String command="CLASSPATH="+quote(apk)+" /system/bin/app_process /system/bin "
            +RootMain.class.getName()+" --lang "+Text.language()+" --package "+quote(game.packageName)+" "+action+(width==null?"":" "+width);
        Process process=new ProcessBuilder("su","-c",command).redirectErrorStream(true).start();
        ExecutorService reader=Executors.newSingleThreadExecutor();
        Future<String> captured=reader.submit(()-> {
            ByteArrayOutputStream output=new ByteArrayOutputStream();byte[] buffer=new byte[4096];int count;
            try(InputStream input=process.getInputStream()) {
                while((count=input.read(buffer))!=-1) {
                    if(output.size()+count>1000000) throw new IOException(Text.t("诊断输出超出预期","診断出力が想定サイズを超えました","Diagnostic output exceeded the expected size"));
                    output.write(buffer,0,count);
                }
            }
            return output.toString("UTF-8");
        });
        try {
            // A new su authorization can wait for user input. File writes run
            // off the UI thread; killing the Activity never interrupts a
            // partially written game resource because replacement is atomic.
            if(!process.waitFor(120,TimeUnit.SECONDS)) throw new IOException(Text.t("Root 请求超时，请授予权限后重新检测","Root リクエストがタイムアウトしました。権限を許可してから再検出してください","The root request timed out. Grant permission, then detect again"));
            String output=captured.get(5,TimeUnit.SECONDS);
            for(String line:output.split("\\r?\\n")) if(line.startsWith(RootMain.RESULT_PREFIX)) {
                return new JSONObject(line.substring(RootMain.RESULT_PREFIX.length()));
            }
            throw new IOException(Text.t("未能启动 Root 文件助手，请检查授权。","Root ファイルヘルパーを起動できませんでした。権限を確認してください。","Could not start the root file helper. Check the permission.")+(output.trim().isEmpty()?"":"\n"+output.substring(0,Math.min(1500,output.length()))));
        } finally { process.destroy();reader.shutdownNow(); }
    }
    private static String quote(String value) { return "'"+value.replace("'","'\\''")+"'"; }
}
