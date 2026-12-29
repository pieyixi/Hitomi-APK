/*
 * Copyright 2016 Hippo Seven
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package app.hitomi.ui;

import static android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION;
import static android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION;

import static app.hitomi.util.ClipboardUtil.createAnnouncerFromClipboardUrl;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.net.ConnectivityManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;
//补一下，不然编译不通过
import android.os.Build;
import android.os.Environment;
//
import androidx.annotation.IdRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AlertDialog;

import com.google.android.material.navigation.NavigationView;
import com.google.android.material.snackbar.Snackbar;
import com.hippo.drawerlayout.DrawerLayout;
import app.hitomi.AppConfig;
import app.hitomi.EhApplication;
import app.hitomi.R;
import app.hitomi.Settings;
import app.hitomi.callBack.ImageChangeCallBack;
import app.hitomi.client.EhCookieStore;
import app.hitomi.client.EhTagDatabase;
import app.hitomi.client.EhUrl;
import app.hitomi.client.EhUrlOpener;
import app.hitomi.client.EhUtils;
import app.hitomi.client.data.ListUrlBuilder;
import app.hitomi.ui.main.UserImageChange;
import app.hitomi.ui.scene.BaseScene;
import app.hitomi.ui.scene.download.DownloadLabelsScene;
import app.hitomi.ui.scene.download.DownloadsScene;
import app.hitomi.ui.scene.gallery.list.FavoritesScene;
import app.hitomi.ui.scene.gallery.detail.GalleryDetailScene;
import app.hitomi.ui.scene.GalleryInfoScene;
import app.hitomi.ui.scene.gallery.list.GalleryListScene;
import app.hitomi.ui.scene.GalleryPreviewsScene;
import app.hitomi.ui.scene.history.HistoryScene;
import app.hitomi.ui.scene.ProgressScene;
import app.hitomi.ui.scene.SecurityScene;
import app.hitomi.ui.scene.SolidScene;
import app.hitomi.ui.splash.SplashActivity;
import app.hitomi.widget.EhDrawerLayout;
import app.hitomi.widget.LimitsCountView;
import app.hitomi.core.io.UniFileInputStreamPipe;
import app.hitomi.core.network.Network;
import app.hitomi.core.scene.Announcer;
import app.hitomi.core.scene.SceneFragment;
import app.hitomi.core.scene.StageActivity;
import app.hitomi.core.unifile.UniFile;
import app.hitomi.core.util.BitmapUtils;
import app.hitomi.core.util.GifHandler;
import app.hitomi.core.util.PermissionRequester;
import app.hitomi.core.widget.AvatarImageView;
import app.hitomi.core.lib.yorozuya.IOUtils;
import app.hitomi.core.lib.yorozuya.ResourcesUtils;
import app.hitomi.core.lib.yorozuya.SimpleHandler;
import app.hitomi.core.lib.yorozuya.ViewUtils;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.LinkedList;
import java.util.List;

import okhttp3.Cookie;
import okhttp3.HttpUrl;

public final class MainActivity extends StageActivity
        implements NavigationView.OnNavigationItemSelectedListener, ImageChangeCallBack, DrawerLayout.DrawerListener {

    private static final int PERMISSION_REQUEST_WRITE_EXTERNAL_STORAGE = 0;

    private static final int REQUEST_CODE_SETTINGS = 0;

    private static final String KEY_NAV_CHECKED_ITEM = "nav_checked_item";
//    private static final String KEY_CLIP_TEXT_HASH_CODE = "clip_text_hash_code";

    /*---------------
     Whole life cycle
     ---------------*/
    @Nullable
    private EhDrawerLayout mDrawerLayout;
    @Nullable
    private NavigationView mNavView;
    @Nullable
    private FrameLayout mRightDrawer;
    @Nullable
    private AvatarImageView mAvatar;
    @Nullable
    private ImageView mHeaderBackground;
    @Nullable
    private TextView mDisplayName;
    @Nullable
    private LimitsCountView limitsCountView;
    @Nullable
    UserImageChange userImageChange;

    private int mNavCheckedItem = 0;

    GifHandler gifHandler;

    Bitmap backgroundBit;

    Handler handlerB = new Handler(Looper.getMainLooper()) {
        @Override
        public void handleMessage(@NonNull Message msg) {
            if (isFinishing() || isDestroyed() || gifHandler == null || !gifHandler.isValid()
                    || backgroundBit == null || backgroundBit.isRecycled() || mHeaderBackground == null) {
                return;
            }
            int mNextFrame = gifHandler.updateFrame(backgroundBit);
            if (mNextFrame > 0) {
                mHeaderBackground.setImageBitmap(backgroundBit);
                handlerB.sendEmptyMessageDelayed(1, mNextFrame);
            }
        }
    };

    static {
        registerLaunchMode(SecurityScene.class, SceneFragment.LAUNCH_MODE_SINGLE_TASK);
        registerLaunchMode(GalleryListScene.class, SceneFragment.LAUNCH_MODE_SINGLE_TOP);
        registerLaunchMode(GalleryDetailScene.class, SceneFragment.LAUNCH_MODE_STANDARD);
        registerLaunchMode(GalleryInfoScene.class, SceneFragment.LAUNCH_MODE_STANDARD);
        registerLaunchMode(GalleryPreviewsScene.class, SceneFragment.LAUNCH_MODE_STANDARD);
        registerLaunchMode(DownloadsScene.class, SceneFragment.LAUNCH_MODE_SINGLE_TASK);
        registerLaunchMode(DownloadLabelsScene.class, SceneFragment.LAUNCH_MODE_SINGLE_TASK);
        registerLaunchMode(FavoritesScene.class, SceneFragment.LAUNCH_MODE_SINGLE_TASK);
        registerLaunchMode(HistoryScene.class, SceneFragment.LAUNCH_MODE_SINGLE_TOP);
        registerLaunchMode(app.hitomi.ui.scene.SettingsScene.class, SceneFragment.LAUNCH_MODE_SINGLE_TASK);
        registerLaunchMode(ProgressScene.class, SceneFragment.LAUNCH_MODE_STANDARD);
    }

    @Override
    protected int getThemeResId(int theme) {
        switch (theme) {
            case Settings.THEME_LIGHT:
            default:
                return R.style.AppTheme_Main;
            case Settings.THEME_DARK:
                return R.style.AppTheme_Main_Dark;
            case Settings.THEME_BLACK:
                return R.style.AppTheme_Main_Black;
        }
    }

    @Override
    public int getContainerViewId() {
        return R.id.fragment_container;
    }

    @NonNull
    @Override
    protected Announcer getLaunchAnnouncer() {
        if (!TextUtils.isEmpty(Settings.getSecurity())) {
            return new Announcer(SecurityScene.class);
        } else {
            Bundle args = new Bundle();
            args.putString(GalleryListScene.KEY_ACTION, Settings.getLaunchPageGalleryListSceneAction());
            return new Announcer(GalleryListScene.class).setArgs(args);
        }
    }

    // Sometimes scene can't show directly
    @Nullable
    private Announcer processAnnouncer(Announcer announcer) {
        if (getSceneCount() > 0 && isSolid()) {
            return null;
        }
        if (0 == getSceneCount() && !TextUtils.isEmpty(Settings.getSecurity())) {
            Bundle newArgs = new Bundle();
            newArgs.putString(SecurityScene.KEY_TARGET_SCENE, announcer.getClazz().getName());
            newArgs.putBundle(SecurityScene.KEY_TARGET_ARGS, announcer.getArgs());
            return new Announcer(SecurityScene.class).setArgs(newArgs);
        }
        return announcer;
    }

    private File saveImageToTempFile(UniFile file) {
        if (null == file) {
            return null;
        }

        Bitmap bitmap = null;
        try {
            bitmap = BitmapUtils.decodeStream(new UniFileInputStreamPipe(file),
                    -1, -1, 500 * 500, false, false, null);
        } catch (OutOfMemoryError e) {
            // Ignore
        }
        if (null == bitmap) {
            return null;
        }

        File temp = AppConfig.createTempFile();
        if (null == temp) {
            return null;
        }

        OutputStream os = null;
        try {
            os = new FileOutputStream(temp);
            bitmap.compress(Bitmap.CompressFormat.JPEG, 90, os);
            return temp;
        } catch (IOException e) {
            return null;
        } finally {
            IOUtils.closeQuietly(os);
        }
    }

    private boolean handleIntent(Intent intent) {
        if (intent == null) {
            return false;
        }

        String action = intent.getAction();
        String watchedQuery = intent.getStringExtra("watchlist_query");
        if (watchedQuery != null) {
            String label = app.hitomi.engine.bridge.HitomiData.queryLabel(watchedQuery);
            if (TextUtils.isEmpty(label)) {
                return false;
            }
            ListUrlBuilder builder = new ListUrlBuilder();
            builder.setPupilQueryJson(watchedQuery);
            Announcer announcer = processAnnouncer(GalleryListScene.getStartAnnouncer(builder));
            if (announcer != null) {
                startScene(announcer);
                return true;
            }
            return false;
        }
        if (Intent.ACTION_VIEW.equals(action)) {
            Uri uri = intent.getData();
            if (uri == null) {
                return false;
            }
            Announcer announcer = EhUrlOpener.parseUrl(uri.toString());
            if (announcer != null) {
                Announcer processed = processAnnouncer(announcer);
                if (processed != null) {
                    startScene(processed);
                    return true;
                }
            }
        } else if (Intent.ACTION_SEND.equals(action)) {
            String type = intent.getType();
            if ("text/plain".equals(type)) {
                ListUrlBuilder builder = new ListUrlBuilder();
                builder.setKeyword(intent.getStringExtra(Intent.EXTRA_TEXT));
                Announcer processed = processAnnouncer(GalleryListScene.getStartAnnouncer(builder));
                if (processed != null) {
                    startScene(processed);
                    return true;
                }
            }
        }

        return false;
    }

    @Override
    protected void onUnrecognizedIntent(@Nullable Intent intent) {
        Class<?> clazz = getTopSceneClass();
        if (clazz != null && SolidScene.class.isAssignableFrom(clazz)) {
            // TODO the intent lost
            return;
        }

        if (!handleIntent(intent)) {
            boolean handleUrl = false;
            if (intent != null && Intent.ACTION_VIEW.equals(intent.getAction())) {
                handleUrl = true;
                Toast.makeText(this, R.string.error_cannot_parse_the_url, Toast.LENGTH_SHORT).show();
            }

            if (0 == getSceneCount()) {
                if (handleUrl) {
                    finish();
                } else {
                    Bundle args = new Bundle();
                    args.putString(GalleryListScene.KEY_ACTION, Settings.getLaunchPageGalleryListSceneAction());
                    startScene(processAnnouncer(new Announcer(GalleryListScene.class).setArgs(args)));
                }
            }
        }
    }

    @Nullable
    @Override
    protected Announcer onStartSceneFromIntent(@NonNull Class<?> clazz, @Nullable Bundle args) {
        if (getSceneCount() > 0 && isSolid()) {
            return null;
        }
        return processAnnouncer(new Announcer(clazz).setArgs(args));
    }

    @Override
    protected void onCreate2(@Nullable Bundle savedInstanceState) {
        Intent intent = getIntent();
        if (intent != null) {
            boolean res = intent.getBooleanExtra(SplashActivity.KEY_RESTART,false);
            if (res){
                savedInstanceState = null;
            }
        }
        setContentView(R.layout.activity_main);
        if (savedInstanceState == null) app.hitomi.engine.bridge.HitomiData.beginSearchSession();

        mDrawerLayout = (EhDrawerLayout) ViewUtils.$$(this, R.id.draw_view);
        mDrawerLayout.setDrawerListener(this);
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            getWindow().setSoftInputMode((getWindow().getAttributes().softInputMode & ~android.view.WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST)
                    | android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING);
        }
        mNavView = (NavigationView) ViewUtils.$$(this, R.id.nav_view);
        mRightDrawer = (FrameLayout) ViewUtils.$$(this, R.id.right_drawer);
        View headerLayout = mNavView.getHeaderView(0);
        mAvatar = (AvatarImageView) ViewUtils.$$(headerLayout, R.id.avatar);
        mAvatar.setOnClickListener(l -> onAvatarChange());
        mHeaderBackground = (ImageView) ViewUtils.$$(headerLayout, R.id.header_background);
        mHeaderBackground.setOnClickListener(l -> onBackgroundChange());
        initUserImage();
        updateProfile();
        mDisplayName = (TextView) ViewUtils.$$(headerLayout, R.id.display_name);
        TextView mChangeTheme = (TextView) ViewUtils.$$(this, R.id.change_theme);

        limitsCountView = (LimitsCountView) ViewUtils.$$(this, R.id.limits_count_view);

        mDrawerLayout.setStatusBarColor(ResourcesUtils.getAttrColor(this, androidx.appcompat.R.attr.colorPrimaryDark));
//        mDrawerLayout.setStatusBarColor(0);

        if (mNavView != null) {
//            if (Settings.isLogin()){
//                MenuItem newsItem = mNavView.getMenu().findItem(R.id.nav_eh_news);
//                newsItem.setVisible(true);
//            }
            mNavView.setNavigationItemSelectedListener(this);
            mNavView.getMenu().findItem(R.id.nav_subscription).setVisible(false);
        }
        if (Settings.getTheme() == 0) {
            mChangeTheme.setTextColor(getColor(R.color.theme_change_light));

            mChangeTheme.setBackgroundColor(getColor(R.color.white));
        } else if (Settings.getTheme() == 1) {
            mChangeTheme.setTextColor(getColor(R.color.theme_change_other));
            mChangeTheme.setBackgroundColor(getColor(R.color.grey_850));
        } else {
            mChangeTheme.setTextColor(getColor(R.color.theme_change_other));
            mChangeTheme.setBackgroundColor(getColor(R.color.black));
        }

        mChangeTheme.setVisibility(View.GONE);
        mChangeTheme.setOnClickListener(v -> {
            Settings.putTheme(getNextTheme());
            ((EhApplication) getApplication()).recreate();
        });

        if (savedInstanceState == null) {
            onInit();
            checkDownloadLocation();
            if (Settings.getCellularNetworkWarning()) {
                checkCellularNetwork();
            }
        } else {
            onRestore(savedInstanceState);
        }
    }

    private void initUserImage() {
        File headerBackgroundFile = Settings.getUserImageFile(Settings.USER_BACKGROUND_IMAGE);
        initBackgroundImageData(headerBackgroundFile);
    }

    private void releaseGifBackground() {
        handlerB.removeCallbacksAndMessages(null);
        if (gifHandler != null) {
            gifHandler.close();
            gifHandler = null;
        }
    }

    private void initBackgroundImageData(File file) {
        releaseGifBackground();
        if (file != null) {
            String name = file.getName();
            int dot = name.lastIndexOf('.');
            String ext = dot >= 0 ? name.substring(dot + 1) : "";
            if ("gif".equalsIgnoreCase(ext)) {
                GifHandler handler = new GifHandler(file.getAbsolutePath());
                int width = handler.getWidth();
                int height = handler.getHeight();
                if (handler.isValid() && width > 0 && height > 0) {
                    gifHandler = handler;
                    backgroundBit = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
                    int nextFrame = gifHandler.updateFrame(backgroundBit);
                    if (mHeaderBackground != null) {
                        mHeaderBackground.setImageBitmap(backgroundBit);
                    }
                    if (nextFrame > 0) {
                        handlerB.sendEmptyMessageDelayed(1, nextFrame);
                    }
                } else {
                    handler.close();
                }
            } else {
                backgroundBit = BitmapFactory.decodeFile(file.getPath());
                if (mHeaderBackground != null && backgroundBit != null) {
                    mHeaderBackground.setImageBitmap(backgroundBit);
                }
            }
        }
    }

    @Override
    public void backgroundSourceChange(File file) {
        initBackgroundImageData(file);
    }

    private String getThemeText() {
        int resId;
        switch (Settings.getTheme()) {
            default:
            case Settings.THEME_LIGHT:
                resId = R.string.theme_light;
                break;
            case Settings.THEME_DARK:
                resId = R.string.theme_dark;
                break;
            case Settings.THEME_BLACK:
                resId = R.string.theme_black;
                break;
        }
        return getString(resId);
    }

    private int getNextTheme() {
        switch (Settings.getTheme()) {
            default:
            case Settings.THEME_LIGHT:
                return Settings.THEME_DARK;
            case Settings.THEME_DARK:
                return Settings.THEME_BLACK;
            case Settings.THEME_BLACK:
                return Settings.THEME_LIGHT;
        }
    }

    private void checkDownloadLocation() {
        UniFile uniFile = Settings.getDownloadLocation();
        // null == uniFile for first start
        if (null == uniFile || uniFile.ensureDir()) {
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.waring)
                .setMessage(R.string.invalid_download_location)
                .setPositiveButton(R.string.get_it, null)
                .show();
    }

    private void checkCellularNetwork() {
        if (Network.getActiveNetworkType(this) == ConnectivityManager.TYPE_MOBILE) {
            showTip(R.string.cellular_network_warning, BaseScene.LENGTH_SHORT);
        }
    }

    private void onInit() {
        // Check permission
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (!Environment.isExternalStorageManager()) {
                requestAllFilesAccessPermissionSafely();
            }
        } else {
            PermissionRequester.request(this, Manifest.permission.WRITE_EXTERNAL_STORAGE,
                    getString(R.string.write_rationale), PERMISSION_REQUEST_WRITE_EXTERNAL_STORAGE);
        }
        EhCookieStore store = EhApplication.getEhCookieStore(getApplicationContext());
        List<Cookie> eCookies = store.getCookies(HttpUrl.get(EhUrl.HOST_E));
        List<Cookie> exCookies = store.getCookies(HttpUrl.get(EhUrl.HOST_EX));
        List<Cookie> cookies = new LinkedList<>(eCookies);
        cookies.addAll(exCookies);

        String ipbMemberId = null;
        String ipbPassHash = null;
        String igneous = null;

        for (int i = 0, n = cookies.size(); i < n; i++) {
            Cookie cookie = cookies.get(i);
            switch (cookie.name()) {
                case EhCookieStore.KEY_IPD_MEMBER_ID:
                    ipbMemberId = cookie.value();
                    break;
                case EhCookieStore.KEY_IPD_PASS_HASH:
                    ipbPassHash = cookie.value();
                    break;
                case EhCookieStore.KEY_IGNEOUS:
                    igneous = cookie.value();
                    break;
            }
        }
//        if (ipbMemberId != null || ipbPassHash != null || igneous != null) {
//            Settings.setLoginState(true);
//        } else {
//            Settings.setLoginState(false);
//        }
        Settings.setLoginState(ipbMemberId != null || ipbPassHash != null || igneous != null);
    }

    /**
     * Some ROMs reject the app-specific all-files-access page with SecurityException.
     * Try app-specific page first, then fallback to global management page.
     */
    private void requestAllFilesAccessPermissionSafely() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R){
            Intent appSpecificIntent = new Intent(ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION);
            appSpecificIntent.setData(Uri.parse("package:" + getPackageName()));
            if (startActivityQuietly(appSpecificIntent)) {
                return;
            }

            Intent globalIntent = new Intent(ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION);
            startActivityQuietly(globalIntent);
        }
    }

    private boolean startActivityQuietly(@NonNull Intent intent) {
        try {
            startActivity(intent);
            return true;
        } catch (ActivityNotFoundException | SecurityException ignored) {
            return false;
        }
    }

    private void onRestore(Bundle savedInstanceState) {
        mNavCheckedItem = savedInstanceState.getInt(KEY_NAV_CHECKED_ITEM);
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(KEY_NAV_CHECKED_ITEM, mNavCheckedItem);
    }

    @Override
    protected void onStop() {
        super.onStop();
        handlerB.removeCallbacksAndMessages(null);
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (gifHandler != null && gifHandler.isValid() && backgroundBit != null && !backgroundBit.isRecycled()) {
            handlerB.removeCallbacksAndMessages(null);
            handlerB.sendEmptyMessageDelayed(1, 100);
        }
    }

    @Override
    protected void onDestroy() {
        releaseGifBackground();
        PermissionRequester.clearCallback();
        userImageChange = null;
        super.onDestroy();

        mDrawerLayout = null;
        mNavView = null;
        mRightDrawer = null;
        mAvatar = null;
        mHeaderBackground = null;
        mDisplayName = null;
        limitsCountView = null;
        backgroundBit = null;
    }

    @Override
    protected void onResume() {
        super.onResume();

        setNavCheckedItem(mNavCheckedItem);

        checkClipboardUrl();
    }

    @Override
    protected void onTransactScene() {
        super.onTransactScene();

        checkClipboardUrl();
    }

    private void checkClipboardUrl() {
        SimpleHandler.getInstance().postDelayed(() -> {
            if (!isSolid()) {
                checkClipboardUrlInternal();
            }
        }, 300);
    }

    private boolean isSolid() {
        Class<?> topClass = getTopSceneClass();
        return topClass == null || SolidScene.class.isAssignableFrom(topClass);
    }

    private String getTextFromClipboard() {
        ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        try {
            if (clipboard != null) {
                ClipData clip = clipboard.getPrimaryClip();
                if (clip != null && clip.getItemCount() > 0 && clip.getItemAt(0).getText() != null) {
                    return clip.getItemAt(0).getText().toString();
                }
            }
        } catch (RuntimeException ignore) {
        }
        return null;
    }



    private void checkClipboardUrlInternal() {
        String text = getTextFromClipboard();
        int hashCode = text != null ? text.hashCode() : 0;

        if (text != null && hashCode != 0 && Settings.getClipboardTextHashCode() != hashCode) {
            Announcer announcer = createAnnouncerFromClipboardUrl(text);
            if (announcer != null && mDrawerLayout != null) {
                Snackbar snackbar = Snackbar.make(mDrawerLayout, R.string.clipboard_gallery_url_snack_message, Snackbar.LENGTH_INDEFINITE);
                snackbar.setAction(R.string.clipboard_gallery_url_snack_action, v -> startScene(announcer));
                snackbar.show();
            }
        }

        Settings.putClipboardTextHashCode(hashCode);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode,
                                           @NonNull String[] permissions, @NonNull int[] grantResults) {
        if (requestCode == PERMISSION_REQUEST_WRITE_EXTERNAL_STORAGE) {
            if (grantResults.length == 1 && grantResults[0] != PackageManager.PERMISSION_GRANTED) {
                Toast.makeText(this, R.string.you_rejected_me, Toast.LENGTH_SHORT).show();
            }
        } else {
            PermissionRequester.onRequestPermissionsResult(requestCode, grantResults);
            super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        }
    }

    private BaseScene activeDrawerScene;
    private boolean rightDrawerPending;
    private final androidx.activity.OnBackPressedCallback drawerBack = new androidx.activity.OnBackPressedCallback(false) {
        @Override public void handleOnBackPressed() {
            if (mDrawerLayout != null && mDrawerLayout.isDrawersVisible()) {
                mDrawerLayout.closeDrawers();
            } else {
                setEnabled(false);
                getOnBackPressedDispatcher().onBackPressed();
            }
        }
    };

    private void syncDrawerBackCallback() {
        boolean visible = mDrawerLayout != null && mDrawerLayout.isDrawersVisible();
        if (visible) {
            if (!drawerBack.isEnabled()) {
                drawerBack.remove();
                drawerBack.setEnabled(true);
                getOnBackPressedDispatcher().addCallback(this, drawerBack);
            }
        } else if (drawerBack.isEnabled()) {
            drawerBack.setEnabled(false);
        }
    }

    @Override protected boolean canPreviewBack() { return !isDrawersVisible(); }

    @Override protected boolean onRootSceneBack(SceneFragment scene) {
        if (!(scene instanceof BaseScene base)) return false;
        int selected = base.getNavCheckedItem();
        if (selected == 0 || selected == R.id.nav_homepage) return false;
        Bundle args = new Bundle();
        args.putString(GalleryListScene.KEY_ACTION, GalleryListScene.ACTION_HOMEPAGE);
        switchRootScene("nav:" + R.id.nav_homepage, new Announcer(GalleryListScene.class).setArgs(args));
        return true;
    }


    @Override protected String getRootSceneKey(SceneFragment scene) {
        int id = scene instanceof BaseScene base ? base.getNavCheckedItem() : 0;
        return id == 0 ? null : "nav:" + id;
    }

    @Override protected void onSceneActivated(SceneFragment scene) {
        if (!(scene instanceof BaseScene base) || mRightDrawer == null || mDrawerLayout == null) return;
        base.onSceneActivated();
        if (activeDrawerScene == base) return;
        activeDrawerScene = base;
        mRightDrawer.removeAllViews();
        View drawer = base.peekDrawerView();
        rightDrawerPending = base.hasDrawerView() && drawer == null;
        if (base.hasDrawerView()) {
            if (mRightDrawer.getParent() == null) {
                DrawerLayout.LayoutParams params = new DrawerLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT);
                params.gravity = Gravity.RIGHT;
                mDrawerLayout.addView(mRightDrawer, params);
            }
            mRightDrawer.setVisibility(View.VISIBLE);
            mRightDrawer.addView(drawer != null ? drawer : new View(this), new FrameLayout.LayoutParams(-1, -1));
            mDrawerLayout.setDrawerLockMode(DrawerLayout.LOCK_MODE_UNLOCKED, Gravity.RIGHT);
        } else {
            mDrawerLayout.setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED, Gravity.RIGHT);
            mRightDrawer.setVisibility(View.GONE);
            if (mRightDrawer.getParent() == mDrawerLayout) mDrawerLayout.removeView(mRightDrawer);
        }
    }

    private void ensureRightDrawerContent() {
        if (!rightDrawerPending || activeDrawerScene == null || mRightDrawer == null) return;
        rightDrawerPending = false;
        View content = activeDrawerScene.createDrawerView(activeDrawerScene.getLayoutInflater2(), mRightDrawer, null);
        mRightDrawer.removeAllViews();
        if (content != null) mRightDrawer.addView(content);
        else setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED, Gravity.RIGHT);
    }

    @Override public void onSceneViewDestroyed(SceneFragment scene) {
        super.onSceneViewDestroyed(scene);
        if (scene == activeDrawerScene) {
            activeDrawerScene.destroyDrawerView();
            activeDrawerScene = null;
        }
    }

    public void updateProfile() {
        if (null != mAvatar) {
            String avatarUrl = Settings.getAvatar();
            if (TextUtils.isEmpty(avatarUrl)) {
                File userAvatarFile = Settings.getUserImageFile(Settings.USER_AVATAR_IMAGE);
                if (userAvatarFile != null) {
                    Bitmap bitmap = BitmapFactory.decodeFile(userAvatarFile.getPath());
                    Drawable drawable = new BitmapDrawable(mAvatar.getResources(), bitmap);
                    mAvatar.load(drawable);
                } else {
                    mAvatar.load(R.drawable.default_avatar);
                }
            } else {
                mAvatar.load(avatarUrl, avatarUrl);
            }
        }

        if (null != mDisplayName) {
            String displayName = Settings.getDisplayName();
            if (TextUtils.isEmpty(displayName)) {
                displayName = getString(R.string.default_display_name);
            }
            mDisplayName.setText(displayName);
        }

    }

    public void addAboveSnackView(View view) {
        if (mDrawerLayout != null) {
            mDrawerLayout.addAboveSnackView(view);
        }
    }

    public void removeAboveSnackView(View view) {
        if (mDrawerLayout != null) {
            mDrawerLayout.removeAboveSnackView(view);
        }
    }

    /**
     * 更换壁纸
     */
    public void onBackgroundChange() {
        if (userImageChange != null) {
            userImageChange = null;
        }
        userImageChange = new UserImageChange(MainActivity.this,
                UserImageChange.CHANGE_BACKGROUND,
                getLayoutInflater(),
                LayoutInflater.from(MainActivity.this),
                this
        );
        userImageChange.showImageChangeDialog();
    }

    /**
     * 更换头像
     */
    public void onAvatarChange() {
        if (userImageChange != null) {
            userImageChange = null;
        }
        userImageChange = new UserImageChange(MainActivity.this,
                UserImageChange.CHANGE_AVATAR,
                getLayoutInflater(),
                LayoutInflater.from(MainActivity.this),
                this
        );

        userImageChange.showImageChangeDialog();
    }

    public void setDrawerLockMode(int lockMode, int edgeGravity) {
        if (mDrawerLayout != null) {
            if (edgeGravity == Gravity.RIGHT && (mRightDrawer == null || mRightDrawer.getChildCount() == 0)) lockMode = DrawerLayout.LOCK_MODE_LOCKED_CLOSED;
            mDrawerLayout.setDrawerLockMode(lockMode, edgeGravity);
        }
    }

    public void openDrawer(int drawerGravity) {
        if (drawerGravity == Gravity.RIGHT) ensureRightDrawerContent();
        if (drawerGravity == Gravity.RIGHT && (mRightDrawer == null || mRightDrawer.getChildCount() == 0)) return;
        if (mDrawerLayout != null) {
            mDrawerLayout.openDrawer(drawerGravity);
        }
    }

    public void closeDrawer(int drawerGravity) {
        if (drawerGravity == Gravity.RIGHT && (mRightDrawer == null || mRightDrawer.getChildCount() == 0)) return;
        if (mDrawerLayout != null) {
            mDrawerLayout.closeDrawer(drawerGravity);
        }
    }

    public void toggleDrawer(int drawerGravity) {
        if (drawerGravity == Gravity.RIGHT) ensureRightDrawerContent();
        if (drawerGravity == Gravity.RIGHT && (mRightDrawer == null || mRightDrawer.getChildCount() == 0)) return;
        if (mDrawerLayout != null) {
            if (mDrawerLayout.isDrawerOpen(drawerGravity)) {
                mDrawerLayout.closeDrawer(drawerGravity);
            } else {
                mDrawerLayout.openDrawer(drawerGravity);
            }
        }
    }

    public void setDrawerGestureBlocker(DrawerLayout.GestureBlocker gestureBlocker) {
        if (mDrawerLayout != null) {
            mDrawerLayout.setGestureBlocker(gestureBlocker);
        }
    }

    public boolean isDrawersVisible() {
        if (mDrawerLayout != null) {
            return mDrawerLayout.isDrawersVisible();
        } else {
            return false;
        }
    }

    public void setNavCheckedItem(@IdRes int resId) {
        mNavCheckedItem = resId;
        if (mNavView != null) {
            if (resId == 0) {
                mNavView.setCheckedItem(R.id.nav_stub);
            } else {
                mNavView.setCheckedItem(resId);
            }
        }
    }

    public void showTip(@StringRes int id, int length) {
        showTip(getString(id), length);
    }

    /**
     * If activity is running, show snack bar, otherwise show toast
     */
    public void showTip(CharSequence message, int length) {
        if (null != mDrawerLayout) {
            Snackbar.make(mDrawerLayout, message,
                    length == BaseScene.LENGTH_LONG ? 5000 : 3000).show();
        } else {
            Toast.makeText(this, message,
                    length == BaseScene.LENGTH_LONG ? Toast.LENGTH_LONG : Toast.LENGTH_SHORT).show();
        }
    }

    @SuppressLint("RtlHardcoded")
    @Override
    public void onBackPressed() {
        if (mDrawerLayout != null && (mDrawerLayout.isDrawerOpen(Gravity.LEFT) ||
                mDrawerLayout.isDrawerOpen(Gravity.RIGHT))) {
            mDrawerLayout.closeDrawers();
        } else {
            super.onBackPressed();
        }
    }

    @SuppressLint({"NonConstantResourceId", "RtlHardcoded"})
    @Override
    public boolean onNavigationItemSelected(MenuItem item) {
        if (item.isChecked()) { if (mDrawerLayout != null) mDrawerLayout.closeDrawers(); return true; }
        int id = item.getItemId();

        switch (item.getItemId()) {
            case R.id.nav_homepage:
                Bundle nav_homepage = new Bundle();
                nav_homepage.putString(GalleryListScene.KEY_ACTION, GalleryListScene.ACTION_HOMEPAGE);
                switchRootScene("nav:" + id, new Announcer(GalleryListScene.class)
                        .setArgs(nav_homepage));
                break;
            case R.id.nav_subscription:
                Bundle nav_subscription = new Bundle();
                nav_subscription.putString(GalleryListScene.KEY_ACTION, GalleryListScene.ACTION_SUBSCRIPTION);
                switchRootScene("nav:" + id, new Announcer(GalleryListScene.class)
                        .setArgs(nav_subscription));
                break;
            case R.id.nav_whats_hot:
                Bundle nav_whats_hot = new Bundle();
                nav_whats_hot.putString(GalleryListScene.KEY_ACTION, GalleryListScene.ACTION_WHATS_HOT);
                switchRootScene("nav:" + id, new Announcer(GalleryListScene.class)
                        .setArgs(nav_whats_hot));
                break;
            case R.id.nav_favourite:
                switchRootScene("nav:" + id, new Announcer(FavoritesScene.class));
                break;
            case R.id.nav_history:
                switchRootScene("nav:" + id, new Announcer(HistoryScene.class));
                break;
            case R.id.nav_downloads:
                switchRootScene("nav:" + id, new Announcer(DownloadsScene.class));
                break;
            case R.id.nav_settings:
                switchRootScene("nav:" + id, new Announcer(app.hitomi.ui.scene.SettingsScene.class));
                break;
            default:
                throw new IllegalStateException("Unexpected value: " + item.getItemId());
        }

        if (id != R.id.nav_stub && mDrawerLayout != null) {
            mDrawerLayout.closeDrawers();
        }

        if (limitsCountView != null) {
            limitsCountView.hide();
        }
        return true;
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == REQUEST_CODE_SETTINGS) {
            if (RESULT_OK == resultCode) {
                refreshTopScene();
            }
            return;
        }
        if (resultCode == RESULT_OK)
            if ((requestCode == UserImageChange.TAKE_CAMERA || requestCode == UserImageChange.PICK_PHOTO) && userImageChange != null) {
                userImageChange.saveImageForResult(requestCode, resultCode, data, mAvatar);
                return;
            }
        super.onActivityResult(requestCode, resultCode, data);
    }

    @Override
    public void onDrawerSlide(View drawerView, float percent) {
        if (drawerView == mRightDrawer && percent > 0f) ensureRightDrawerContent();
        syncDrawerBackCallback();
    }

    @Override
    public void onDrawerOpened(View drawerView) {
        syncDrawerBackCallback();
    }

    @Override
    public void onDrawerClosed(View drawerView) {
        syncDrawerBackCallback();
        if (limitsCountView != null) {
            limitsCountView.hide();
        }
    }

    @Override
    public void onDrawerStateChanged(View drawerView, int newState) {
        syncDrawerBackCallback();
    }
}
