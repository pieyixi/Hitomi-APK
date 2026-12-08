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

package com.hippo.scene;

import android.content.Intent;
import android.content.res.Configuration;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import androidx.lifecycle.Lifecycle;
import java.util.ArrayDeque;
import java.util.LinkedHashMap;
import java.util.Iterator;
import android.util.Log;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.fragment.app.FragmentTransaction;

import com.hippo.ehviewer.R;
import com.hippo.ehviewer.ui.EhActivity;
import com.hippo.lib.yorozuya.AssertUtils;
import com.hippo.lib.yorozuya.IntIdGenerator;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

public abstract class StageActivity extends EhActivity {

    private static final String TAG = StageActivity.class.getSimpleName();

    public static final String ACTION_START_SCENE = "start_scene";

    public static final String KEY_SCENE_NAME = "stage_activity_scene_name";
    public static final String KEY_SCENE_ARGS = "stage_activity_scene_args";

    private static final String KEY_STAGE_ID = "stage_activity_stage_id";
    private static final String KEY_SCENE_TAG_LIST = "stage_activity_scene_tag_list";
    private static final String KEY_NEXT_ID = "stage_activity_next_id";

    private final ArrayList<String> mSceneTagList = new ArrayList<>();
    private final ArrayList<String> mDelaySceneTagList = new ArrayList<>();
    private final AtomicInteger mIdGenerator = new AtomicInteger();

    private int mStageId = IntIdGenerator.INVALID_ID;
    private final Handler navigationHandler = new Handler(Looper.getMainLooper());
    private final ArrayDeque<Runnable> navigationQueue = new ArrayDeque<>();
    private final LinkedHashMap<String, String> rootScenes = new LinkedHashMap<>(4, .75f, true);
    private boolean navigationCommitting;
    private boolean committingBackPreview;
    private View previewFront;
    private SceneFragment previewPrevious;
    private SceneFragment departingScene;
    private static final int ROOT_CACHE_SIZE = 2;
    private static final String ROOT_KEYS = "hitomi.navigation.root_keys";
    private static final String ROOT_TAGS = "hitomi.navigation.root_tags";


    private final SceneViewComparator mSceneViewComparator = new SceneViewComparator();

    private final class SceneViewComparator implements Comparator<View> {

        private int getIndex(View view) {
            Object o = view.getTag(R.id.fragment_tag);
            if (o instanceof String) {
                return mDelaySceneTagList.indexOf(o);
            } else {
                return -1;
            }
        }

        @Override
        public int compare(View lhs, View rhs) {
            return getIndex(lhs) - getIndex(rhs);
        }
    }

    private static final Map<Class<?>, Integer> sLaunchModeMap = new HashMap<>();

    public static void registerLaunchMode(Class<?> clazz, @SceneFragment.LaunchMode int launchMode) {
        if (launchMode != SceneFragment.LAUNCH_MODE_STANDARD &&
                launchMode != SceneFragment.LAUNCH_MODE_SINGLE_TOP &&
                launchMode != SceneFragment.LAUNCH_MODE_SINGLE_TASK) {
            throw new IllegalStateException("Invalid launch mode: " + launchMode);
        }
        sLaunchModeMap.put(clazz, launchMode);
    }

    public abstract int getContainerViewId();

    /**
     * @return {@code true} for start scene
     */
    private boolean startSceneFromIntent(Intent intent) {
        String clazzStr = intent.getStringExtra(KEY_SCENE_NAME);
        if (null == clazzStr) {
            return false;
        }

        Class clazz;
        try {
            clazz = Class.forName(clazzStr);
        } catch (ClassNotFoundException e) {
            Log.e(TAG, "Can't find class " + clazzStr, e);
            return false;
        }

        Bundle args = intent.getBundleExtra(KEY_SCENE_ARGS);

        Announcer announcer = onStartSceneFromIntent(clazz, args);
        if (announcer == null) {
            return false;
        }

        startScene(announcer);
        return true;
    }

    /**
     * Start scene from {@code Intent}, it might be not safe,
     * Correct it here.
     *
     * @return {@code null} for do not start scene
     */
    @Nullable
    protected Announcer onStartSceneFromIntent(@NonNull Class<?> clazz, @Nullable Bundle args) {
        return new Announcer(clazz).setArgs(args);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);

        if (intent == null || !ACTION_START_SCENE.equals(intent.getAction()) ||
                !startSceneFromIntent(intent)) {
            onUnrecognizedIntent(intent);
        }
    }

    /**
     * Called when launch with action {@code android.intent.action.MAIN}
     */
    @Nullable
    protected abstract Announcer getLaunchAnnouncer();

    /**
     * Can't recognize intent in first time {@code onCreate} and {@code onNewIntent},
     * null included.
     */
    protected void onUnrecognizedIntent(@Nullable Intent intent) {}

    /**
     * Call {@code setContentView} here. Do <b>NOT</b> call {@code startScene} here
     */
    protected abstract void onCreate2(@Nullable Bundle savedInstanceState);

    @Override
    protected final void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        if (savedInstanceState != null) {
            mStageId = savedInstanceState.getInt(KEY_STAGE_ID, IntIdGenerator.INVALID_ID);
            ArrayList<String> list = savedInstanceState.getStringArrayList(KEY_SCENE_TAG_LIST);
            if (list != null) {
                mSceneTagList.addAll(list);
                mDelaySceneTagList.addAll(list);
            }
            mIdGenerator.lazySet(savedInstanceState.getInt(KEY_NEXT_ID));
            ArrayList<String> keys = savedInstanceState.getStringArrayList(ROOT_KEYS);
            ArrayList<String> tags = savedInstanceState.getStringArrayList(ROOT_TAGS);
            if (keys != null && tags != null) for (int i = 0; i < Math.min(keys.size(), tags.size()); i++) rootScenes.put(keys.get(i), tags.get(i));
        }

        if (mStageId == IntIdGenerator.INVALID_ID) {
            ((SceneApplication) getApplicationContext()).registerStageActivity(this);
        } else {
            ((SceneApplication) getApplicationContext()).registerStageActivity(this, mStageId);
        }

        // Create layout
        onCreate2(savedInstanceState);
        getOnBackPressedDispatcher().addCallback(this, new androidx.activity.OnBackPressedCallback(true) {
            @Override public void handleOnBackStarted(@NonNull androidx.activity.BackEventCompat event) { beginBackPreview(); }
            @Override public void handleOnBackProgressed(@NonNull androidx.activity.BackEventCompat event) { updateBackPreview(event.getProgress(), event.getSwipeEdge()); }
            @Override public void handleOnBackCancelled() { cancelBackPreview(); }
            @Override public void handleOnBackPressed() {
                committingBackPreview = previewFront != null;
                // Commit the surface at its current gesture position. Resetting
                // it here redraws the full page for a frame before removal.
                if (committingBackPreview) {
                    previewFront = null;
                    previewPrevious = null;
                }
                StageActivity.this.onBackPressed();
            }
        });

        Intent intent = getIntent();
        if (savedInstanceState == null) {
            if (intent != null) {
                String action = intent.getAction();
                if (Intent.ACTION_MAIN.equals(action)) {
                    Announcer announcer = getLaunchAnnouncer();
                    if (announcer != null) {
                        startScene(announcer);
                        return;
                    }
                } else if (ACTION_START_SCENE.equals(action)) {
                    if (startSceneFromIntent(intent)) {
                        return;
                    }
                }
            }

            // Can't recognize intent
            onUnrecognizedIntent(intent);
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(KEY_STAGE_ID, mStageId);
        outState.putStringArrayList(KEY_SCENE_TAG_LIST, mSceneTagList);
        outState.putInt(KEY_NEXT_ID, mIdGenerator.get());
        outState.putStringArrayList(ROOT_KEYS, new ArrayList<>(rootScenes.keySet()));
        outState.putStringArrayList(ROOT_TAGS, new ArrayList<>(rootScenes.values()));
    }

    @Override
    protected void onDestroy() {
        navigationQueue.clear();
        navigationHandler.removeCallbacksAndMessages(null);
        super.onDestroy();
        ((SceneApplication) getApplicationContext()).unregisterStageActivity(mStageId);
    }

    public void onSceneViewCreated(SceneFragment scene, Bundle savedInstanceState) {
    }

    public void onSceneViewDestroyed(SceneFragment scene) {
    }

    void onSceneDestroyed(SceneFragment scene) {
        if (departingScene == scene) departingScene = null;
        mDelaySceneTagList.remove(scene.getTag());
        rootScenes.values().removeIf(tag -> tag.equals(scene.getTag()));
    }

    protected void onRegister(int id) {
        mStageId = id;
    }

    protected void onUnregister() {
    }

    protected void onTransactScene() {
    }

    public int getStageId() {
        return mStageId;
    }

    public int getSceneCount() {
        return mSceneTagList.size();
    }

    public int getSceneLaunchMode(Class<?> clazz) {
        Integer integer = sLaunchModeMap.get(clazz);
        if (integer == null) {
            throw new RuntimeException("Not register " + clazz.getName());
        } else {
            return integer;
        }
    }

    private SceneFragment newSceneInstance(Class<?> clazz) {
        try {
            return (SceneFragment) clazz.newInstance();
        } catch (InstantiationException e) {
            throw new IllegalStateException("Can't instance " + clazz.getName(), e);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("The constructor of " +
                    clazz.getName() + " is not visible", e);
        } catch (ClassCastException e) {
            throw new IllegalStateException(clazz.getName() + " can not cast to scene", e);
        }
    }

    protected boolean canPreviewBack() { return true; }

    private void beginBackPreview() {
        resetBackPreview();
        if (navigationCommitting || !canPreviewBack() || mSceneTagList.size() < 2) return;
        SceneFragment front = findSceneByTag(mSceneTagList.get(mSceneTagList.size() - 1));
        SceneFragment previous = findSceneByTag(mSceneTagList.get(mSceneTagList.size() - 2));
        if (front == null || previous == null || !front.supportsBackPreview() || front.getView() == null || previous.getView() == null) return;
        front.finishSceneAnimator();
        if (front.getView().getParent() instanceof android.view.ViewGroup container) androidx.transition.TransitionManager.endTransitions(container);
        previewFront = front.getView(); previewPrevious = previous;
        previewFront.animate().cancel();
        View underlay = previous.getView();
        underlay.animate().cancel(); underlay.setAlpha(1f); underlay.setTranslationX(0f);
        underlay.setVisibility(View.VISIBLE);
    }

    private void updateBackPreview(float progress, int edge) {
        if (previewFront == null) return;
        float direction = edge == androidx.activity.BackEventCompat.EDGE_RIGHT ? -1f : 1f;
        float p = Math.max(0f, Math.min(1f, progress));
        previewFront.setTranslationX(direction * previewFront.getWidth() * .28f * p);
        // The page follows the edge horizontally at its original size.
    }

    private void cancelBackPreview() {
        final View front = previewFront;
        final SceneFragment previous = previewPrevious;
        previewFront = null; previewPrevious = null;
        if (front == null) return;
        front.animate().translationX(0f).scaleX(1f).scaleY(1f).setDuration(160)
                .withEndAction(() -> { if (previous != null && previous.isHidden() && previous.getView() != null) previous.getView().setVisibility(View.GONE); }).start();
    }

    private void resetBackPreview() {
        if (previewFront != null) {
            previewFront.animate().cancel(); previewFront.setTranslationX(0f);
            previewFront.setScaleX(1f); previewFront.setScaleY(1f);
        }
        if (previewPrevious != null && previewPrevious.isHidden() && previewPrevious.getView() != null) previewPrevious.getView().setVisibility(View.GONE);
        previewFront = null; previewPrevious = null;
    }

    @Override protected void onResumeFragments() {
        super.onResumeFragments();
        if (!navigationCommitting) activateTopScene();
        navigationHandler.post(this::drainNavigation);
    }

    protected void onSceneActivated(SceneFragment scene) { }
    @Nullable protected String getRootSceneKey(SceneFragment scene) { return null; }
    protected boolean onRootSceneBack(SceneFragment scene) { return false; }

    private void activateTopScene() {
        if (isFinishing() || isDestroyed() || mSceneTagList.isEmpty()) return;
        SceneFragment scene = findSceneByTag(mSceneTagList.get(mSceneTagList.size() - 1));
        if (scene == null || scene.getView() == null) return;
        if (mSceneTagList.size() == 1) {
            String key = getRootSceneKey(scene);
            if (key != null) rootScenes.put(key, scene.getTag());
        }
        onSceneActivated(scene);
    }

    private void enqueueNavigation(Runnable action) {
        navigationQueue.add(action);
        drainNavigation();
    }

    private void drainNavigation() {
        FragmentManager manager = getSupportFragmentManager();
        if (navigationCommitting || navigationQueue.isEmpty() || manager.isStateSaved() || manager.isDestroyed() || isFinishing()) return;
        navigationCommitting = true;
        try { navigationQueue.removeFirst().run(); }
        catch (RuntimeException error) { navigationCommitting = false; throw error; }
    }

    private void navigationComplete() {
        activateTopScene();
        onTransactScene();
        navigationCommitting = false;
        navigationHandler.post(this::drainNavigation);
    }

    private void commitNavigation(FragmentTransaction transaction) {
        transaction.setReorderingAllowed(true).runOnCommit(this::navigationComplete).commit();
    }

    private static void clearTransitions(Fragment fragment) {
        fragment.setSharedElementEnterTransition(null);
        fragment.setSharedElementReturnTransition(null);
        fragment.setEnterTransition(null);
        fragment.setExitTransition(null);
    }

    private void configureMotion(FragmentTransaction transaction, TransitionHelper helper,
                                 Fragment current, Fragment target, boolean returning, boolean root) {
        if (departingScene != null) {
            SceneFragment departing = departingScene; departingScene = null;
            departing.finishSceneAnimator();
        }
        // Finish the previous shared-element owner before another capture. The
        // fragment transaction may have committed while its 220ms move still runs.
        View container = findViewById(getContainerViewId());
        if (container instanceof android.view.ViewGroup group) androidx.transition.TransitionManager.endTransitions(group);
        if (current instanceof SceneFragment scene) scene.finishSceneAnimator();
        clearTransitions(target);
        if (committingBackPreview) {
            committingBackPreview = false;
            if (current != null) clearTransitions(current);
            if (current instanceof SceneFragment scene) departingScene = scene;
            transaction.setCustomAnimations(0, R.animator.page_return_exit);
            return;
        }
        if (current != null) clearTransitions(current);
        if (root) {
            // The drawer already supplies the transition. Fading an entire root
            // surface dims every cached cover and then brightens it again.
            transaction.setCustomAnimations(0, 0);
            return;
        }
        if (current != null && helper != null && helper.onTransition(this, transaction, current, target)) return;
        if (returning && !root) {
            if (current instanceof SceneFragment scene) departingScene = scene;
            transaction.setCustomAnimations(0, R.animator.page_return_exit);
            return;
        }
        transaction.setCustomAnimations(returning ? R.animator.page_back_enter : R.animator.page_enter,
                R.animator.page_exit);
    }

    private void retainUnderlay(FragmentTransaction transaction, Fragment current) {
        if (current == null) return;
        transaction.hide(current).setMaxLifecycle(current, Lifecycle.State.STARTED);
        // Only the immediately preceding stack page and two root tabs keep their views.
        for (int i = 0; i < mSceneTagList.size() - 2; i++) {
            String tag = mSceneTagList.get(i);
            Fragment older = getSupportFragmentManager().findFragmentByTag(tag);
            if (!rootScenes.containsValue(tag) && older != null && !older.isDetached()) transaction.detach(older);
        }
    }

    private void reveal(FragmentTransaction transaction, Fragment fragment) {
        if (fragment instanceof SceneFragment scene) scene.finishSceneAnimator();
        if (fragment.getView() != null) {
            View view = fragment.getView();
            view.animate().cancel(); view.setAlpha(1f); view.setTranslationX(0f);
            view.setScaleX(1f); view.setScaleY(1f);
        }
        if (fragment.isDetached()) transaction.attach(fragment);
        transaction.show(fragment).setMaxLifecycle(fragment, Lifecycle.State.RESUMED).setPrimaryNavigationFragment(fragment);
    }

    public void startScene(Announcer announcer) { enqueueNavigation(() -> pushScene(announcer)); }

    private void pushScene(Announcer announcer) {
        FragmentManager manager = getSupportFragmentManager();
        int mode = getSceneLaunchMode(announcer.clazz);
        SceneFragment current = mSceneTagList.isEmpty() ? null : findSceneByTag(mSceneTagList.get(mSceneTagList.size() - 1));
        if (current != null && announcer.clazz.isInstance(current) && mode == SceneFragment.LAUNCH_MODE_SINGLE_TOP) {
            if (announcer.args != null) current.onNewArguments(announcer.args);
            navigationComplete();
            return;
        }
        if (mode == SceneFragment.LAUNCH_MODE_SINGLE_TASK) {
            for (int i = 0; i < mSceneTagList.size(); i++) {
                SceneFragment target = findSceneByTag(mSceneTagList.get(i));
                if (target == null || !announcer.clazz.isInstance(target)) continue;
                FragmentTransaction transaction = manager.beginTransaction();
                configureMotion(transaction, null, current, target, true, false);
                for (int j = mSceneTagList.size() - 1; j > i; j--) {
                    Fragment removed = manager.findFragmentByTag(mSceneTagList.remove(j));
                    if (removed != null) transaction.remove(removed);
                }
                reveal(transaction, target);
                if (announcer.args != null) target.onNewArguments(announcer.args);
                commitNavigation(transaction);
                return;
            }
        }
        SceneFragment target = newSceneInstance(announcer.clazz);
        target.setArguments(announcer.args);
        String tag = Integer.toString(mIdGenerator.getAndIncrement());
        mSceneTagList.add(tag);
        mDelaySceneTagList.add(tag);
        if (announcer.requestFrom != null) target.addRequest(announcer.requestFrom.getTag(), announcer.requestCode);
        FragmentTransaction transaction = manager.beginTransaction();
        configureMotion(transaction, announcer.tranHelper, current, target, false, false);
        retainUnderlay(transaction, current);
        transaction.add(getContainerViewId(), target, tag).setPrimaryNavigationFragment(target);
        commitNavigation(transaction);
    }

    public void startSceneFirstly(Announcer announcer) { switchRootScene(announcer.clazz.getName(), announcer); }

    /** Root tabs share one navigation rule and a bounded, lifecycle-paused cache. */
    public void switchRootScene(String key, Announcer announcer) {
        enqueueNavigation(() -> {
            FragmentManager manager = getSupportFragmentManager();
            SceneFragment current = mSceneTagList.isEmpty() ? null : findSceneByTag(mSceneTagList.get(mSceneTagList.size() - 1));
            String cached = rootScenes.get(key);
            SceneFragment target = cached == null ? null : findSceneByTag(cached);
            boolean reused = target != null && announcer.clazz.isInstance(target);
            if (!reused) {
                target = newSceneInstance(announcer.clazz);
                target.setArguments(announcer.args);
                cached = Integer.toString(mIdGenerator.getAndIncrement());
                mDelaySceneTagList.add(cached);
            }
            FragmentTransaction transaction = manager.beginTransaction();
            configureMotion(transaction, null, current, target, false, true);
            for (String tag : new ArrayList<>(mSceneTagList)) {
                Fragment old = manager.findFragmentByTag(tag);
                if (old == null || old == target) continue;
                if (rootScenes.containsValue(tag)) transaction.hide(old).setMaxLifecycle(old, Lifecycle.State.STARTED);
                else transaction.remove(old);
            }
            rootScenes.put(key, cached);
            while (rootScenes.size() > ROOT_CACHE_SIZE) {
                Iterator<Map.Entry<String, String>> iterator = rootScenes.entrySet().iterator();
                Map.Entry<String, String> oldest = iterator.next();
                String evicted = oldest.getValue(); iterator.remove();
                Fragment old = manager.findFragmentByTag(evicted);
                if (old != null && old != target) transaction.remove(old);
            }
            mSceneTagList.clear(); mSceneTagList.add(cached);
            if (reused) {
                reveal(transaction, target);
                target.onRootSelected(announcer.args);
            } else transaction.add(getContainerViewId(), target, cached).setPrimaryNavigationFragment(target);
            commitNavigation(transaction);
        });
    }

    int getSceneIndex(SceneFragment scene) { return getTagIndex(scene.getTag()); }
    int getTagIndex(String tag) { return mSceneTagList.indexOf(tag); }
    void sortSceneViews(List<View> views) { Collections.sort(views, mSceneViewComparator); }

    public void finishScene(SceneFragment scene) { finishScene(scene, null); }
    public void finishScene(SceneFragment scene, TransitionHelper helper) {
        String tag = scene.getTag();
        enqueueNavigation(() -> popScene(tag, helper));
    }

    private void popScene(String tag, TransitionHelper helper) {
        FragmentManager manager = getSupportFragmentManager();
        SceneFragment current = findSceneByTag(tag);
        int index = mSceneTagList.indexOf(tag);
        if (current == null || index < 0) { navigationComplete(); return; }
        if (mSceneTagList.size() == 1) {
            boolean handled = onRootSceneBack(current);
            navigationComplete();
            if (!handled) finish();
            return;
        }
        SceneFragment target = index == mSceneTagList.size() - 1 ? findSceneByTag(mSceneTagList.get(index - 1)) : null;
        FragmentTransaction transaction = manager.beginTransaction();
        if (target != null) {
            configureMotion(transaction, helper, current, target, true, false);
            reveal(transaction, target);
        }
        transaction.remove(current);
        mSceneTagList.remove(index);
        current.returnResult(this);
        commitNavigation(transaction);
    }

    public void refreshTopScene() {
        enqueueNavigation(() -> {
            SceneFragment top = mSceneTagList.isEmpty() ? null : findSceneByTag(mSceneTagList.get(mSceneTagList.size() - 1));
            if (top == null) { navigationComplete(); return; }
            // Detach and attach cannot be folded into a single reordered transaction.
            getSupportFragmentManager().beginTransaction().detach(top).commitNow();
            FragmentTransaction transaction = getSupportFragmentManager().beginTransaction();
            transaction.attach(top).show(top).setMaxLifecycle(top, Lifecycle.State.RESUMED).setPrimaryNavigationFragment(top);
            commitNavigation(transaction);
        });
    }

    @Override
    public void onBackPressed() {
        if (navigationCommitting) { navigationHandler.post(this::onBackPressed); return; }
        int size = mSceneTagList.size();
        if (size == 0) return;
        String tag = mSceneTagList.get(size - 1);
        SceneFragment scene;
        Fragment fragment = getSupportFragmentManager().findFragmentByTag(tag);
        if (fragment == null) {
            Log.e(TAG, "onBackPressed: Can't find scene by tag: " + tag);
            return;
        }
        if (!(fragment instanceof SceneFragment)) {
            Log.e(TAG, "onBackPressed: The fragment is not SceneFragment");
            return;
        }

        scene = (SceneFragment) fragment;
        scene.onBackPressed();
    }

    public SceneFragment findSceneByTag(String tag) {
        FragmentManager fragmentManager = getSupportFragmentManager();
        Fragment fragment = fragmentManager.findFragmentByTag(tag);
        if (fragment != null) {
            return (SceneFragment) fragment;
        } else {
            return null;
        }
    }

    @Nullable
    public Class<?> getTopSceneClass() {
        int index = mSceneTagList.size() - 1;
        if (index < 0) {
            return null;
        }
        String tag = mSceneTagList.get(index);
        Fragment fragment = getSupportFragmentManager().findFragmentByTag(tag);
        if (null == fragment) {
            return null;
        }
        return fragment.getClass();
    }

    @Override
    public void applyOverrideConfiguration(Configuration overrideConfiguration) {
        if (overrideConfiguration != null){
            int uiMode = overrideConfiguration.uiMode;
            overrideConfiguration.setTo(getApplicationContext().getResources().getConfiguration());
            overrideConfiguration.uiMode = uiMode;
        }
        super.applyOverrideConfiguration(overrideConfiguration);
    }
}
