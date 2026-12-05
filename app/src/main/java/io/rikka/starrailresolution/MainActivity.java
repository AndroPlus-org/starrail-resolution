package io.rikka.starrailresolution;

import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import io.rikka.starrailresolution.core.ResolutionSpec;
import io.rikka.starrailresolution.core.FrameRateMenu;
import io.rikka.starrailresolution.core.GameTarget;
import io.rikka.starrailresolution.core.Text;
import org.json.*;
import java.util.*;
import java.util.concurrent.*;
import rikka.shizuku.Shizuku;

public final class MainActivity extends Activity {
    private static final int BG=0xff10141d,CARD=0xff1b2230,TEXT=0xffe6edf9,MUTED=0xffa7b4ca,ACCENT=0xff8cbaff;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final ArrayList<Button> actions=new ArrayList<>();
    private final Map<Button,Integer> presetWidths=new LinkedHashMap<>();
    private static final int SHIZUKU_PERMISSION_REQUEST=1001;
    private TextView state,current,details,selectionDimensions,rangeMinimum,rangeMaximum,preview,notice,diagnostics;
    private SeekBar resolutionSlider;
    private GridLayout presetGrid;
    private Button apply,undo,restore,refresh,frameRateButton;
    private TextView frameRateStatus;
    private ProgressBar progress;
    private PrivilegedGateway gateway;
    private RadioGroup authorization;
    private RadioButton rootMethod,shizukuMethod;
    private RadioGroup gameSelection;
    private GameTarget selectedGame=GameTarget.INTERNATIONAL;
    private TextView authorizationStatus;
    private boolean useShizuku,permissionPending,busy,ready;
    private String pendingAction;
    private Integer pendingWidth;
    private final Shizuku.OnRequestPermissionResultListener permissionListener=(code,result)->runOnUiThread(()-> {
        if(code!=SHIZUKU_PERMISSION_REQUEST || !permissionPending || isDestroyed()) return;
        permissionPending=false;setBusy(false);
        if(result==PackageManager.PERMISSION_GRANTED) executeAction(pendingAction,pendingWidth);
        else authorizationFailed(getString(R.string.shizuku_permission_denied));
    });
    private final Shizuku.OnBinderReceivedListener binderReceived=()->runOnUiThread(this::updateAuthorizationStatus);
    private final Shizuku.OnBinderDeadListener binderDead=()->runOnUiThread(()-> {
        if(isDestroyed()) return;
        updateAuthorizationStatus();
        if(useShizuku && permissionPending) {
            permissionPending=false;setBusy(false);
            authorizationFailed(getString(R.string.shizuku_stopped_during_auth));
        } else if(useShizuku && !busy) authorizationFailed(getString(R.string.shizuku_stopped));
    });
    private JSONObject latest;
    private int screenWidth,screenHeight;

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        // Messages from the privileged worker follow the Activity language,
        // including a per-app language selected in the system settings.
        Text.setLanguage(getResources().getConfiguration().getLocales().get(0).getLanguage());
        Point size=new Point();getWindowManager().getDefaultDisplay().getRealSize(size);
        screenWidth=Math.max(size.x,size.y);screenHeight=Math.min(size.x,size.y);
        try {selectedGame=GameTarget.forPackage(getPreferences(MODE_PRIVATE).getString("gamePackage",GameTarget.INTERNATIONAL.packageName));}
        catch(java.io.IOException invalid) {android.util.Log.w("MainActivity","Invalid saved game selection",invalid);}
        useShizuku=getPreferences(MODE_PRIVATE).getString("authorization","root").equals("shizuku");
        selectGateway();buildUi();
        Shizuku.addRequestPermissionResultListener(permissionListener);
        Shizuku.addBinderReceivedListenerSticky(binderReceived);
        Shizuku.addBinderDeadListener(binderDead);
        int selected=Math.max(ResolutionSpec.minimumLongEdge(screenWidth),(int)Math.round(screenWidth*2.0/3));
        try {selected=Integer.parseInt(getPreferences(MODE_PRIVATE).getString("selectedWidth",Integer.toString(selected)));}
        catch(NumberFormatException ignored) {}
        if(saved!=null) selected=saved.getInt("selectedWidth",selected);
        resolutionSlider.setProgress(Math.max(ResolutionSpec.minimumLongEdge(screenWidth),Math.min(screenWidth,selected)));
        updatePreview();
        run("status",null);
    }

    private void buildUi() {
        FrameLayout outer=new FrameLayout(this);outer.setBackgroundColor(BG);
        outer.setOnApplyWindowInsetsListener((view,insets)-> {
            android.graphics.Insets bars=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.ime());
            view.setPadding(bars.left,bars.top,bars.right,bars.bottom);return insets;
        });
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);outer.addView(scroll);
        FrameLayout centering=new FrameLayout(this);scroll.addView(centering);
        LinearLayout body=new LinearLayout(this);body.setOrientation(LinearLayout.VERTICAL);body.setPadding(dp(20),dp(26),dp(20),dp(30));
        FrameLayout.LayoutParams centered=new FrameLayout.LayoutParams(-1,-2,Gravity.TOP|Gravity.CENTER_HORIZONTAL);
        centering.addView(body,centered);
        outer.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)-> {
            int available=outer.getWidth()-outer.getPaddingLeft()-outer.getPaddingRight();
            int wanted=Math.min(available,dp(760));
            if(body.getLayoutParams().width!=wanted) { body.getLayoutParams().width=wanted;body.requestLayout(); }
        });
        add(body,label(getString(R.string.app_name),27,TEXT,true),0);
        add(body,label(getString(R.string.subtitle),14,MUTED,false),8);
        addGameSelection(body);
        addAuthorization(body);
        state=label(getString(R.string.state_detecting),13,ACCENT,false);add(body,state,16);
        progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);progress.setIndeterminate(true);
        progress.setIndeterminateTintList(ColorStateList.valueOf(ACCENT));add(body,progress,12);

        LinearLayout currentCard=card(body,20);
        add(currentCard,label(getString(R.string.current_highest_label),13,MUTED,false),0);
        current=label(getString(R.string.loading),36,TEXT,true);add(currentCard,current,10);
        details=label(getString(R.string.details_placeholder),13,MUTED,false);add(currentCard,details,8);

        LinearLayout selection=card(body,16);add(selection,label(getString(R.string.slider_title),19,TEXT,true),0);
        selectionDimensions=label("",34,TEXT,true);add(selection,selectionDimensions,14);
        add(selection,label(getString(R.string.dimension_caption),13,MUTED,false),4);
        resolutionSlider=new SeekBar(this);
        // Android clamps a new minimum to the widget's existing maximum.
        // Set the real maximum first so the default maximum of 100 cannot
        // silently lower the intended 720-pixel bound.
        resolutionSlider.setMax(screenWidth);resolutionSlider.setMin(ResolutionSpec.minimumLongEdge(screenWidth));
        resolutionSlider.setKeyProgressIncrement(1);resolutionSlider.setMinHeight(dp(48));
        resolutionSlider.setProgressTintList(ColorStateList.valueOf(ACCENT));
        resolutionSlider.setThumbTintList(ColorStateList.valueOf(ACCENT));
        resolutionSlider.setProgressBackgroundTintList(ColorStateList.valueOf(0xff3a475d));
        resolutionSlider.setContentDescription(getString(R.string.slider_description));add(selection,resolutionSlider,12);
        LinearLayout range=new LinearLayout(this);range.setOrientation(LinearLayout.HORIZONTAL);
        rangeMinimum=label("",12,MUTED,false);rangeMaximum=label("",12,MUTED,false);rangeMaximum.setGravity(Gravity.END);
        range.addView(rangeMinimum,new LinearLayout.LayoutParams(0,-2,1));
        range.addView(rangeMaximum,new LinearLayout.LayoutParams(0,-2,1));add(selection,range,0);
        addPresets(selection);
        preview=label("",14,ACCENT,false);add(selection,preview,10);
        // Slider gestures stage a target locally and never write game files
        // or restart the game. Keep the selected long edge as the displayed
        // intent; derive its short edge with the same aspect-ratio conversion
        // used by the file worker. Presets stage the same value through this
        // slider; free dragging never snaps to one of those shortcuts.
        resolutionSlider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar slider,int value,boolean fromUser) {updatePreview();}
            public void onStartTrackingTouch(SeekBar slider) {slider.getParent().requestDisallowInterceptTouchEvent(true);}
            public void onStopTrackingTouch(SeekBar slider) {
                slider.getParent().requestDisallowInterceptTouchEvent(false);
                rememberSelection();
            }
        });
        apply=button(getString(R.string.apply_resolution),true);apply.setOnClickListener(v-> {
            try {
                int value=resolutionSlider.getProgress();
                ResolutionSpec.forLongEdge(value,screenWidth,screenHeight);
                rememberSelection();
                run("apply",value);
            } catch(Exception e) { showMessage(e.getMessage(),false); }
        });add(body,apply,18);
        LinearLayout frameRate=card(body,16);
        add(frameRate,label(getString(R.string.fps_title),19,TEXT,true),0);
        frameRateStatus=label(getString(R.string.not_detected),14,MUTED,false);add(frameRate,frameRateStatus,8);
        frameRateButton=button(getString(R.string.fps_show),false);
        frameRateButton.setOnClickListener(v->run(latest.optBoolean("fpsMenuEnabled")?"fps-off":"fps-on",null));
        add(frameRate,frameRateButton,10);
        notice=label("",14,MUTED,false);notice.setTextIsSelectable(true);add(body,notice,12);
        LinearLayout recovery=card(body,16);add(recovery,label(getString(R.string.backup_title),19,TEXT,true),0);
        undo=button(getString(R.string.undo),false);undo.setOnClickListener(v->run("undo",null));add(recovery,undo,12);
        restore=button(getString(R.string.restore_original),false);restore.setOnClickListener(v->run("official",null));add(recovery,restore,8);
        add(recovery,label(getString(R.string.backup_note),12,MUTED,false),10);
        refresh=button(getString(R.string.refresh),false);refresh.setOnClickListener(v->run("status",null));add(body,refresh,16);
        add(body,label(getString(R.string.footer_note),12,MUTED,false),16);
        Button log=button(getString(R.string.diagnostics_toggle),false);add(body,log,14);
        diagnostics=label("",12,MUTED,false);diagnostics.setTextIsSelectable(true);diagnostics.setVisibility(View.GONE);add(body,diagnostics,8);
        log.setOnClickListener(v-> {
            diagnostics.setVisibility(diagnostics.getVisibility()==View.VISIBLE?View.GONE:View.VISIBLE);
            ((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText(getString(R.string.diagnostics_clip_label),diagnostics.getText()));
            Toast.makeText(this,getString(R.string.diagnostics_copied),Toast.LENGTH_SHORT).show();
        });
        setContentView(outer);outer.requestApplyInsets();setBusy(false);
    }

    private void run(String action,Integer width) {
        if(useShizuku) {
            try {
                if(!Shizuku.pingBinder()) {authorizationFailed(getString(R.string.shizuku_not_running_action));return;}
                if(Shizuku.isPreV11()) {authorizationFailed(getString(R.string.shizuku_outdated));return;}
                if(Shizuku.checkSelfPermission()!=PackageManager.PERMISSION_GRANTED) {
                    if(Shizuku.shouldShowRequestPermissionRationale()) {
                        authorizationFailed(getString(R.string.shizuku_allow_in_manager));return;
                    }
                    // Keep the requested operation until the asynchronous
                    // permission result arrives. A denial never triggers su
                    // or retries a potentially completed write implicitly.
                    pendingAction=action;pendingWidth=width;permissionPending=true;
                    setBusy(true);state.setText(getString(R.string.waiting_shizuku));
                    showMessage(getString(R.string.allow_in_shizuku_prompt),true);
                    Shizuku.requestPermission(SHIZUKU_PERMISSION_REQUEST);return;
                }
            } catch(RuntimeException error) {
                permissionPending=false;setBusy(false);
                android.util.Log.w("MainActivity","Shizuku authorization failed",error);
                authorizationFailed(getString(R.string.shizuku_auth_failed,error.getMessage()));return;
            }
        }
        executeAction(action,width);
    }

    private void executeAction(String action,Integer width) {
        if(isDestroyed()) return;
        PrivilegedGateway selected=gateway;
        setBusy(true);state.setText(action.equals("status")?getString(R.string.state_reading):getString(R.string.state_processing));
        showMessage(action.equals("status")?(useShizuku?getString(R.string.message_reading_shizuku):getString(R.string.message_reading_root)):
            getString(R.string.message_processing),true);
        worker.submit(()-> {
            JSONObject result;
            try { result=selected.execute(action,width); }
            catch(Exception e) {
                android.util.Log.e("MainActivity","Privileged operation failed: "+action,e);
                result=new JSONObject();try { result.put("ok",false).put("error",e.getMessage()); } catch(JSONException ignored) {}
            }
            JSONObject output=result;
            runOnUiThread(()-> {
                if(isDestroyed()) return;
                setBusy(false);
                updateAuthorizationStatus();
                try { diagnostics.setText(output.toString(2)); } catch(JSONException ignored) {diagnostics.setText(output.toString());}
                if(!output.optBoolean("ok")) {
                    ready=false;state.setText(getString(R.string.state_failed));showMessage(output.optString("error",getString(R.string.operation_failed)),false);updateEnabled();return;
                }
                latest=output;ready=true;
                screenWidth=output.optInt("screenWidth",screenWidth);screenHeight=output.optInt("screenHeight",screenHeight);
                current.setText("≈ "+output.optString("predicted"));
                String gpu=output.optString("gpu");
                if(FrameRateMenu.UNKNOWN_GPU.equals(gpu)) gpu=getString(R.string.unknown_gpu);
                String info=output.optString("gameLabel",selectedGame.displayName())+" "+output.optString("version")+" · "+gpu;
                if(output.optInt("grade",-1)!=output.optInt("highestGrade")) info+="\n"+getString(R.string.choose_highest_grade);
                details.setText(info);
                boolean officialVerified=output.optBoolean("officialVerified",true);
                state.setText(officialVerified?getString(R.string.state_connected_verified):getString(R.string.state_connected_unverified));
                String defaultMessage=getString(R.string.message_config_loaded);
                if(!output.optBoolean("canRestoreOriginal")) {
                    defaultMessage+=" "+output.optString("restoreError",getString(R.string.no_original_backup))+"。";
                }
                showMessage(output.optString("message",defaultMessage),true);
                resolutionSlider.setMin(0);resolutionSlider.setMax(screenWidth);
                resolutionSlider.setMin(ResolutionSpec.minimumLongEdge(screenWidth));
                refreshPresets();resolutionSlider.setKeyProgressIncrement(1);updatePreview();updateEnabled();
            });
        });
    }

    private void addAuthorization(LinearLayout body) {
        LinearLayout section=card(body,16);add(section,label(getString(R.string.authorization_title),16,TEXT,true),0);
        authorization=new RadioGroup(this);authorization.setOrientation(LinearLayout.HORIZONTAL);
        rootMethod=new RadioButton(this);rootMethod.setId(View.generateViewId());rootMethod.setText("Root");rootMethod.setTextColor(TEXT);
        shizukuMethod=new RadioButton(this);shizukuMethod.setId(View.generateViewId());shizukuMethod.setText("Shizuku");shizukuMethod.setTextColor(TEXT);
        rootMethod.setButtonTintList(ColorStateList.valueOf(ACCENT));shizukuMethod.setButtonTintList(ColorStateList.valueOf(ACCENT));
        authorization.addView(rootMethod,new RadioGroup.LayoutParams(0,-2,1));
        authorization.addView(shizukuMethod,new RadioGroup.LayoutParams(0,-2,1));
        authorization.check(useShizuku?shizukuMethod.getId():rootMethod.getId());add(section,authorization,8);
        authorizationStatus=label("",13,MUTED,false);add(section,authorizationStatus,8);updateAuthorizationStatus();
        Button connect=button(getString(R.string.authorize_and_detect),false);connect.setOnClickListener(v->run("status",null));add(section,connect,10);
        authorization.setOnCheckedChangeListener((group,id)-> {
            useShizuku=id==shizukuMethod.getId();selectGateway();
            getPreferences(MODE_PRIVATE).edit().putString("authorization",useShizuku?"shizuku":"root").apply();
            latest=null;ready=false;current.setText(getString(R.string.not_detected));updateEnabled();
            updateAuthorizationStatus();run("status",null);
        });
    }

    private void addGameSelection(LinearLayout body) {
        LinearLayout section=card(body,16);add(section,label(getString(R.string.game_version_title),16,TEXT,true),0);
        gameSelection=new RadioGroup(this);gameSelection.setOrientation(LinearLayout.HORIZONTAL);
        for(GameTarget game:GameTarget.values()) {
            RadioButton choice=new RadioButton(this);choice.setId(View.generateViewId());choice.setTag(game);
            choice.setText(game.displayName());choice.setTextColor(TEXT);choice.setButtonTintList(ColorStateList.valueOf(ACCENT));
            gameSelection.addView(choice,new RadioGroup.LayoutParams(0,-2,1));
            if(game==selectedGame) gameSelection.check(choice.getId());
        }
        add(section,gameSelection,8);
        gameSelection.setOnCheckedChangeListener((group,id)-> {
            selectedGame=(GameTarget)group.findViewById(id).getTag();selectGateway();
            getPreferences(MODE_PRIVATE).edit().putString("gamePackage",selectedGame.packageName).apply();
            latest=null;ready=false;current.setText(getString(R.string.not_detected));details.setText(getString(R.string.game_loading,selectedGame.displayName()));
            updateEnabled();run("status",null);
        });
    }

    private void selectGateway() {gateway=useShizuku?new ShizukuGateway(this,selectedGame):new RootGateway(this,selectedGame);}

    private void updateAuthorizationStatus() {
        if(isDestroyed() || authorizationStatus==null) return;
        String text=getString(R.string.auth_root_hint);
        if(useShizuku) {
            try {
                if(!Shizuku.pingBinder()) text=getString(R.string.auth_shizuku_not_running);
                else if(Shizuku.isPreV11()) text=getString(R.string.auth_shizuku_update);
                else if(Shizuku.checkSelfPermission()!=PackageManager.PERMISSION_GRANTED) text=getString(R.string.auth_shizuku_ready);
                else text=getString(R.string.auth_shizuku_granted,getString(Shizuku.getUid()==0?R.string.mode_root:R.string.mode_adb));
            } catch(RuntimeException error) {text=getString(R.string.auth_shizuku_status_failed,error.getMessage());}
        }
        authorizationStatus.setText(text);
    }

    private void authorizationFailed(String message) {
        ready=false;state.setText(getString(R.string.state_waiting_authorization,useShizuku?"Shizuku":"Root"));showMessage(message,false);updateEnabled();
        try {diagnostics.setText(new JSONObject().put("ok",false).put("authorization",useShizuku?"Shizuku":"Root")
            .put("error",message).toString(2));} catch(JSONException ignored) { }
    }

    private void updatePreview() {
        if(resolutionSlider==null || preview==null) return;
        try {
            int pixels=resolutionSlider.getProgress();
            ResolutionSpec spec=ResolutionSpec.forLongEdge(pixels,screenWidth,screenHeight);
            String dimensions=pixels+" × "+spec.height;
            selectionDimensions.setText(dimensions);resolutionSlider.setStateDescription(getString(R.string.pixels_state,dimensions));
            for(Map.Entry<Button,Integer> preset:presetWidths.entrySet()) {
                boolean selected=preset.getValue()==pixels;
                if(preset.getKey().isSelected()!=selected) {
                    preset.getKey().setSelected(selected);styleButton(preset.getKey(),selected);
                }
            }
            int minimum=ResolutionSpec.minimumLongEdge(screenWidth);
            rangeMinimum.setText(minimum+" × "+ResolutionSpec.forLongEdge(minimum,screenWidth,screenHeight).height);
            rangeMaximum.setText(screenWidth+" × "+screenHeight);
            String text=getString(R.string.preview_hint);
            if(latest!=null) {
                ResolutionSpec old=new ResolutionSpec(latest.optInt("targetWidth"),latest.optInt("targetHeight"));
                double ratio=Math.pow(spec.scale(screenWidth,screenHeight)/old.scale(screenWidth,screenHeight),2);
                text+="\n"+getString(R.string.preview_pixel_ratio,(int)Math.round(ratio*100));
            }
            preview.setText(text);preview.setTextColor(ACCENT);
        } catch(Exception e) {preview.setText(e.getMessage());preview.setTextColor(MUTED);}
    }
    private void addPresets(LinearLayout selection) {
        add(selection,label(getString(R.string.presets_title),13,MUTED,false),14);
        presetGrid=new GridLayout(this);presetGrid.setColumnCount(3);add(selection,presetGrid,4);
        refreshPresets();
    }
    private void refreshPresets() {
        actions.removeAll(presetWidths.keySet());presetWidths.clear();presetGrid.removeAllViews();
        int[] widths=ResolutionSpec.presetLongEdges(screenWidth);
        for(int i=0;i<widths.length;i++) {
            int pixels=widths[i];
            int shortEdge=(int)Math.round((double)pixels*screenHeight/screenWidth);
            Button preset=button(pixels+" × "+shortEdge,false);preset.setTextSize(13);
            presetWidths.put(preset,pixels);
            preset.setOnClickListener(v-> {
                resolutionSlider.setProgress(presetWidths.get(preset));rememberSelection();updatePreview();
            });
            GridLayout.LayoutParams params=new GridLayout.LayoutParams();params.width=0;
            params.columnSpec=GridLayout.spec(i%3,1f);params.rowSpec=GridLayout.spec(i/3);
            params.setMargins(dp(i%3==0?0:4),dp(4),dp(i%3==2?0:4),dp(4));presetGrid.addView(preset,params);
        }
    }
    private void rememberSelection() {
        getPreferences(MODE_PRIVATE).edit().putString("selectedWidth",Integer.toString(resolutionSlider.getProgress())).apply();
    }
    private void setBusy(boolean value) {
        busy=value;if(progress!=null) progress.setVisibility(value?View.VISIBLE:View.GONE);updateEnabled();
    }
    private void updateEnabled() {
        if(apply==null) return;
        for(Button button:actions) button.setEnabled(!busy);
        apply.setEnabled(!busy&&ready);
        boolean menuOn=ready && latest!=null && latest.optBoolean("fpsMenuEnabled");
        boolean canChange=ready && latest!=null && latest.optBoolean("canChangeFpsMenu");
        frameRateButton.setEnabled(!busy && canChange);
        frameRateButton.setText(menuOn?getString(R.string.fps_hide):getString(R.string.fps_show));
        frameRateStatus.setText(!ready?getString(R.string.not_detected):!canChange?latest.optString("fpsMenuError",getString(R.string.fps_unavailable)):
            menuOn?getString(R.string.fps_enabled):
            latest.optBoolean("fpsMenuPartial")?getString(R.string.fps_partial):getString(R.string.fps_disabled));
        restore.setEnabled(!busy&&ready&&latest!=null&&latest.optBoolean("canRestoreOriginal"));
        undo.setEnabled(!busy&&ready&&latest!=null&&latest.optBoolean("canUndo"));
        refresh.setEnabled(!busy);resolutionSlider.setEnabled(!busy);
        rootMethod.setEnabled(!busy);shizukuMethod.setEnabled(!busy);
        if(gameSelection!=null) for(int i=0;i<gameSelection.getChildCount();i++) gameSelection.getChildAt(i).setEnabled(!busy);
    }
    private void showMessage(String text,boolean good) {
        notice.setText(text==null?getString(R.string.operation_failed):text);notice.setTextColor(good?MUTED:0xffffbdab);
    }
    private LinearLayout card(LinearLayout parent,int margin) {
        LinearLayout card=new LinearLayout(this);card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(20),dp(20),dp(20),dp(20));card.setBackground(shape(CARD,18));add(parent,card,margin);return card;
    }
    private TextView label(String text,int size,int color,boolean medium) {
        TextView view=new TextView(this);view.setText(text);view.setTextSize(size);view.setTextColor(color);
        view.setLineSpacing(dp(3),1);view.setTypeface(Typeface.create(medium?"sans-serif-medium":"sans-serif",Typeface.NORMAL));return view;
    }
    private Button button(String text,boolean primary) {
        Button button=new Button(this);button.setText(text);button.setAllCaps(false);button.setTextSize(15);
        button.setMinHeight(dp(50));button.setPadding(dp(14),dp(8),dp(14),dp(8));styleButton(button,primary);
        actions.add(button);return button;
    }
    private void styleButton(Button button,boolean highlighted) {
        button.setTextColor(highlighted?0xff0e243f:TEXT);
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x228cbaff),shape(highlighted?ACCENT:0xff293449,12),null));
    }
    private GradientDrawable shape(int color,int radius) {
        GradientDrawable shape=new GradientDrawable();shape.setColor(color);shape.setCornerRadius(dp(radius));return shape;
    }
    private void add(LinearLayout parent,View child,int top) {
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-1,-2);params.topMargin=dp(top);parent.addView(child,params);
    }
    private int dp(int value) {return Math.round(value*getResources().getDisplayMetrics().density);}
    @Override protected void onSaveInstanceState(Bundle out) {
        out.putInt("selectedWidth",resolutionSlider.getProgress());super.onSaveInstanceState(out);
    }
    @Override protected void onResume() {super.onResume();updateAuthorizationStatus();}
    @Override protected void onDestroy() {
        Shizuku.removeRequestPermissionResultListener(permissionListener);
        Shizuku.removeBinderReceivedListener(binderReceived);Shizuku.removeBinderDeadListener(binderDead);
        super.onDestroy();worker.shutdown();
    }
}
