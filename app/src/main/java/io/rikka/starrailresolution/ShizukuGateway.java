package io.rikka.starrailresolution;

import android.content.*;
import android.content.pm.PackageManager;
import android.os.*;
import org.json.JSONObject;
import rikka.shizuku.Shizuku;
import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.*;
import io.rikka.starrailresolution.core.GameTarget;
import io.rikka.starrailresolution.core.Text;

/** Binds a narrowly scoped Shizuku UserService; it never falls back to su. */
final class ShizukuGateway implements PrivilegedGateway {
    private final Context context;
    private final GameTarget game;

    ShizukuGateway(Context context) {this(context,GameTarget.INTERNATIONAL);}
    ShizukuGateway(Context context,GameTarget game) {this.context=context.getApplicationContext();this.game=game;}

    @Override public JSONObject execute(String action,Integer width) throws Exception {
        if(!PrivilegedGateway.isUserAction(action) && !"selftest".equals(action)) throw new IOException(Text.t("未知操作","不明な操作です","Unknown operation"));
        if(!Shizuku.pingBinder()) throw new IOException(Text.t("Shizuku 未运行，请先启动 Shizuku 后重新检测","Shizuku が起動していません。Shizuku を起動してから再検出してください","Shizuku is not running. Start Shizuku, then detect again"));
        if(Shizuku.checkSelfPermission()!=PackageManager.PERMISSION_GRANTED) throw new IOException(Text.t("尚未授予 Shizuku 权限","Shizuku の権限がまだ許可されていません","Shizuku permission has not been granted yet"));
        CompletableFuture<IFileWorker> connected=new CompletableFuture<>();
        ServiceConnection connection=new ServiceConnection() {
            @Override public void onServiceConnected(ComponentName name,IBinder binder) {
                if(binder!=null && binder.pingBinder()) connected.complete(IFileWorker.Stub.asInterface(binder));
                else connected.completeExceptionally(new IOException(Text.t("Shizuku 文件助手 Binder 不可用","Shizuku ファイルヘルパーの Binder を利用できません","The Shizuku file helper Binder is unavailable")));
            }
            @Override public void onServiceDisconnected(ComponentName name) {
                connected.completeExceptionally(new IOException(Text.t("Shizuku 文件助手已断开，请重新检测","Shizuku ファイルヘルパーが切断されました。再検出してください","The Shizuku file helper disconnected. Detect again")));
            }
        };
        // Give every request a distinct service identity. A retired Activity
        // can then release its own worker without killing a replacement
        // Activity's in-flight write. Teardown happens only after execute has
        // returned, so a UI recreation does not cancel a resource transaction.
        Shizuku.UserServiceArgs args=new Shizuku.UserServiceArgs(new ComponentName(context,ShizukuFileService.class))
            .tag("resolution-"+UUID.randomUUID()).daemon(false)
            .version((int)context.getPackageManager().getPackageInfo(context.getPackageName(),0).getLongVersionCode())
            .processNameSuffix("file_worker");
        try {
            Shizuku.bindUserService(args,connection);
            IFileWorker service=connected.get(20,TimeUnit.SECONDS);
            JSONObject result=new JSONObject(service.execute(action,width==null?0:width,game.packageName,Text.language()));
            result.put("authorization","Shizuku");return result;
        } catch(TimeoutException error) {
            throw new IOException(Text.t("Shizuku 文件助手连接超时，请检查 Shizuku 运行状态","Shizuku ファイルヘルパーへの接続がタイムアウトしました。Shizuku の動作状態を確認してください","Connecting to the Shizuku file helper timed out. Check that Shizuku is running"),error);
        } catch(RemoteException error) {
            // An IPC failure after a write must be surfaced, never retried or
            // switched to another privilege backend: doing so could apply an
            // undo twice. A fresh status request reconciles the existing journal.
            throw new IOException(Text.t("Shizuku 连接中断，请重新检测以确认配置状态","Shizuku との接続が中断されました。再検出して設定の状態を確認してください","The connection to Shizuku was interrupted. Detect again to check the configuration state"),error);
        } finally {
            try {Shizuku.unbindUserService(args,connection,true);}
            catch(RuntimeException error) {android.util.Log.w("ShizukuGateway","Cannot release worker",error);}
        }
    }
}
