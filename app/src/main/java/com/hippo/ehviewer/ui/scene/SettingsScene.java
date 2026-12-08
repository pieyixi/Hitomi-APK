package com.hippo.ehviewer.ui.scene;

import android.os.Bundle;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import androidx.fragment.app.FragmentContainerView;
import androidx.lifecycle.Lifecycle;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;
import com.hippo.ehviewer.R;
import com.hippo.ehviewer.ui.SettingsActivity;
import com.hippo.ehviewer.ui.fragment.SettingsHeaders;

/** 设置进入原生 Scene 导航栈，复用相同进场动画与左侧抽屉。 */
public final class SettingsScene extends ToolbarScene implements PreferenceFragmentCompat.OnPreferenceStartFragmentCallback {
    private final FragmentManager.FragmentLifecycleCallbacks surfaceTargets = new FragmentManager.FragmentLifecycleCallbacks() {
        @Override public void onFragmentViewCreated(@NonNull FragmentManager manager, @NonNull Fragment fragment, @NonNull View view, @Nullable Bundle state) {
            if (view instanceof ViewGroup group) androidx.core.view.ViewGroupCompat.setTransitionGroup(group, true);
            android.util.TypedValue background = new android.util.TypedValue();
            requireContext().getTheme().resolveAttribute(android.R.attr.colorBackground, background, true);
            view.setBackgroundColor(background.data);
        }
    };
    private boolean childCommitPending;
    private boolean cancelPendingChild;
    private int lastChildDepth;
    private android.animation.ValueAnimator pageMotion;
    private View movingPage;
    private Runnable motionEnd;
    private View backFront;
    private Fragment backUnderlay;
    private float backProgress;
    private boolean gesturePop;
    private View retiringFront;
    private CharSequence backFrontTitle;
    private CharSequence backUnderlayTitle;
    private final Object[] blurEffects = new Object[17];
    private final androidx.activity.OnBackPressedCallback childBack = new androidx.activity.OnBackPressedCallback(false) {
        @Override public void handleOnBackStarted(@NonNull androidx.activity.BackEventCompat event) { beginChildPreview(); }
        @Override public void handleOnBackProgressed(@NonNull androidx.activity.BackEventCompat event) { progressChildPreview(event.getProgress(), event.getSwipeEdge()); }
        @Override public void handleOnBackCancelled() { cancelChildPreview(); }
        @Override public void handleOnBackPressed() { backOnePage(); }
    };

    private void backOnePage() {
        if (getChildFragmentManager().isStateSaved()) return;
        if (childCommitPending && getChildFragmentManager().getBackStackEntryCount() == 0) cancelPendingChild = true;
        else if (getChildFragmentManager().getBackStackEntryCount() > 0) {
            if (childCommitPending) return;
            if (backFront == null) beginChildPreview();
            childCommitPending = true;
            gesturePop = true;
            if (backFront != null && backProgress < .35f) {
                // Finish the outgoing fade before changing visibility. The
                // underlay is already being revealed by this same progress.
                animateBackProgress(.35f, Math.max(24, Math.round(70f * (1f - backProgress / .35f))), this::commitChildPop);
            } else commitChildPop();
        }
        else super.onBackPressed();
    }

    private static final String TITLE = "hitomi.settings.page_title";
    private static final String PREVIOUS_PAGE = "hitomi.settings.previous_page";
    private final FragmentManager.OnBackStackChangedListener titleListener = () -> {
        int depth = getChildFragmentManager().getBackStackEntryCount();
        boolean returning = depth < lastChildDepth;
        boolean changed = depth != lastChildDepth;
        lastChildDepth = depth;
        childCommitPending = false;
        updatePageTitle();
        Fragment page = getChildFragmentManager().getPrimaryNavigationFragment();
        View incoming = page == null ? null : page.getView();
        if (gesturePop) {
            // The transaction has hidden the outgoing surface. Never restore its
            // position while it is still being drawn, or replay a second slide.
            resetSurface(retiringFront);
            retiringFront = null;
            gesturePop = false;
            float parentProgress = Math.max(0f, Math.min(1f, (backProgress - .35f) / .65f));
            if (incoming != null) animateSurface(incoming, incoming.getTranslationX(), 1f - parentProgress, incoming.getAlpha(), Math.max(60, Math.round(160f * (1f - parentProgress))), null);
        } else if (changed && incoming != null) {
            animateSurface(incoming, (returning ? -24f : 32f) * getResources().getDisplayMetrics().density, 1f, .9f, returning ? 160 : 180, null);
        }
    };

    private void blur(View view, float amount) {
        if (view != null && android.os.Build.VERSION.SDK_INT >= 31) {
            BlurApi31.apply(view, amount, view.getResources().getDisplayMetrics().density, blurEffects);
        }
    }

    private static final class BlurApi31 {
        static void apply(View view, float amount, float density, Object[] effects) {
            int index = Math.max(0, Math.min(16, Math.round(amount * 16)));
            if (index == 0) { view.setRenderEffect(null); return; }
            if (effects[index] == null) {
                float radius = 6f * density * index / 16f;
                effects[index] = android.graphics.RenderEffect.createBlurEffect(radius, radius, android.graphics.Shader.TileMode.CLAMP);
            }
            view.setRenderEffect((android.graphics.RenderEffect) effects[index]);
        }
    }

    private void resetSurface(View view) {
        if (view == null) return;
        view.setTranslationX(0f);
        view.setScaleX(1f); view.setScaleY(1f); view.setAlpha(1f);
        blur(view, 0f);
    }

    private void stopPageMotion() {
        // Complete the same state trajectory before another navigation owns it.
        // Cancelling a progress animator without its cleanup strands the preview.
        if (pageMotion != null) pageMotion.end();
        resetSurface(movingPage);
        movingPage = null; motionEnd = null;
        resetSurface(toolbarSurface());
    }

    private void animateSurface(View view, float startX, float startBlur, float startAlpha, int duration, Runnable end) {
        stopPageMotion();
        movingPage = view;
        motionEnd = end;
        view.setTranslationX(startX); view.setAlpha(startAlpha); blur(view, startBlur);
        View toolbar = toolbarSurface();
        if (toolbar != null) { toolbar.setTranslationX(startX); toolbar.setAlpha(startAlpha); blur(toolbar, startBlur); }
        android.animation.ValueAnimator animator = android.animation.ValueAnimator.ofFloat(0f, 1f);
        pageMotion = animator;
        animator.setDuration(duration);
        animator.setInterpolator(android.view.animation.AnimationUtils.loadInterpolator(requireContext(), android.R.interpolator.fast_out_slow_in));
        animator.addUpdateListener(value -> {
            float p = (float) value.getAnimatedValue();
            view.setTranslationX(startX * (1f - p));
            view.setAlpha(startAlpha + (1f - startAlpha) * p);
            blur(view, startBlur * (1f - p));
            if (toolbar != null) {
                toolbar.setTranslationX(startX * (1f - p));
                toolbar.setAlpha(startAlpha + (1f - startAlpha) * p);
                blur(toolbar, startBlur * (1f - p));
            }
        });
        animator.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator ended) {
                if (pageMotion != ended) return;
                pageMotion = null; movingPage = null;
                Runnable finished = motionEnd; motionEnd = null;
                resetSurface(view);
                resetSurface(toolbar);
                if (finished != null) finished.run();
            }
        });
        animator.start();
    }

    private View toolbarSurface() { return getView() == null ? null : getView().findViewById(R.id.toolbar); }

    private CharSequence pageTitle(Fragment page) {
        CharSequence title = page == null || page.getArguments() == null ? null : page.getArguments().getCharSequence(TITLE);
        return title == null ? getString(R.string.settings) : title;
    }

    private void beginChildPreview() {
        if (childCommitPending || getChildFragmentManager().isStateSaved()) return;
        stopPageMotion();
        Fragment current = getChildFragmentManager().getPrimaryNavigationFragment();
        String previous = current == null || current.getArguments() == null ? null : current.getArguments().getString(PREVIOUS_PAGE);
        Fragment underlay = previous == null ? null : getChildFragmentManager().findFragmentByTag(previous);
        if (current == null || underlay == null || current.getView() == null || underlay.getView() == null) return;
        backFront = current.getView(); backUnderlay = underlay; backProgress = 0f;
        backFrontTitle = pageTitle(current); backUnderlayTitle = pageTitle(underlay);
        resetSurface(backFront); resetSurface(underlay.getView());
        underlay.getView().setVisibility(View.VISIBLE);
        progressChildPreview(0f, 0);
    }

    private void progressChildPreview(float progress, int edge) {
        if (backFront == null) return;
        backProgress = Math.max(0f, Math.min(1f, progress));
        // Shared-axis fade-through: the child fades out first, then its parent
        // resolves from blur. Reverse the very same state when the finger returns.
        float child = Math.min(1f, backProgress / .35f);
        float parent = Math.max(0f, Math.min(1f, (backProgress - .35f) / .65f));
        float distance = 32f * getResources().getDisplayMetrics().density;
        backFront.setTranslationX(distance * backProgress);
        backFront.setAlpha(1f - child);
        blur(backFront, child);
        if (backUnderlay != null && backUnderlay.getView() != null) {
            View underlay = backUnderlay.getView();
            underlay.setTranslationX(-distance * (1f - parent));
            underlay.setAlpha(parent);
            blur(underlay, 1f - parent);
        }
        View toolbar = toolbarSurface();
        boolean showParent = backProgress >= .35f;
        setTitle(showParent ? backUnderlayTitle : backFrontTitle);
        if (toolbar != null) {
            toolbar.setTranslationX(showParent ? -distance * (1f - parent) : distance * backProgress);
            toolbar.setAlpha(showParent ? parent : 1f - child);
            blur(toolbar, showParent ? 1f - parent : child);
        }
    }

    private void cancelChildPreview() {
        if (backFront == null) return;
        animateBackProgress(0f, 140, this::clearChildPreview);
    }

    private void clearChildPreview() {
        resetSurface(backFront); backFront = null;
        if (backUnderlay != null && backUnderlay.getView() != null) {
            resetSurface(backUnderlay.getView());
            if (backUnderlay.isHidden()) backUnderlay.getView().setVisibility(View.GONE);
        }
        backUnderlay = null;
        resetSurface(toolbarSurface());
        updatePageTitle();
    }

    private void animateBackProgress(float target, int duration, Runnable end) {
        // No new entrance animation: continue from the finger's exact progress.
        stopPageMotion();
        float start = backProgress;
        progressChildPreview(start, 0);
        android.animation.ValueAnimator animator = android.animation.ValueAnimator.ofFloat(start, target);
        pageMotion = animator;
        animator.setDuration(duration);
        animator.setInterpolator(android.view.animation.AnimationUtils.loadInterpolator(requireContext(), android.R.interpolator.fast_out_slow_in));
        animator.addUpdateListener(value -> progressChildPreview((float) value.getAnimatedValue(), 0));
        animator.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator ended) {
                if (pageMotion != ended) return;
                pageMotion = null;
                end.run();
            }
        });
        animator.start();
    }

    private void commitChildPop() {
        if (!isAdded() || getView() == null || getChildFragmentManager().isStateSaved()) {
            gesturePop = false; childCommitPending = false; clearChildPreview(); return;
        }
        retiringFront = backFront;
        backFront = null; backUnderlay = null;
        getChildFragmentManager().popBackStack();
    }

    @Override public boolean supportsBackPreview() { return !childCommitPending && getChildFragmentManager().getBackStackEntryCount() == 0; }

    @Override public int getNavCheckedItem() { return R.id.nav_settings; }

    @Override public View onCreateView3(LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle state) {
        FragmentContainerView content = new FragmentContainerView(inflater.getContext());
        content.setId(R.id.settings);
        content.setLayoutParams(new FrameLayout.LayoutParams(-1, -1));
        return content;
    }

    @Override public void onViewCreated(@NonNull View view, @Nullable Bundle state) {
        super.onViewCreated(view, state);
        FragmentManager manager = getChildFragmentManager();
        lastChildDepth = manager.getBackStackEntryCount();
        requireActivity().getOnBackPressedDispatcher().addCallback(getViewLifecycleOwner(), childBack);
        manager.addOnBackStackChangedListener(titleListener);
        manager.registerFragmentLifecycleCallbacks(surfaceTargets, false);
        if (manager.findFragmentById(R.id.settings) == null) {
            SettingsHeaders headers = new SettingsHeaders();
            manager.beginTransaction().replace(R.id.settings, headers, "settings:headers").setPrimaryNavigationFragment(headers).commitNow();
        } else if (manager.getPrimaryNavigationFragment() == null) {
            for (Fragment page : manager.getFragments()) {
                if (!page.isHidden()) manager.beginTransaction().setPrimaryNavigationFragment(page).commitNow();
            }
        }
        updatePageTitle();
    }

    @Override public boolean onPreferenceStartFragment(@NonNull PreferenceFragmentCompat caller, @NonNull Preference preference) {
        String name = preference.getFragment();
        if (name == null || childCommitPending || getChildFragmentManager().isStateSaved()) return false;
        FragmentManager manager = getChildFragmentManager();
        String tag = "settings:page:" + name;
        Fragment cached = manager.findFragmentByTag(tag);
        Fragment page = cached != null ? cached : manager.getFragmentFactory().instantiate(requireContext().getClassLoader(), name);
        Bundle args = new Bundle(preference.getExtras());
        args.putCharSequence(TITLE, preference.getTitle());
        args.putString(PREVIOUS_PAGE, caller.getTag());
        page.setArguments(args);
        childCommitPending = true;
        cancelPendingChild = false;
        if (cached != null) {
            showPreparedPage(caller, page, name);
        } else {
            // Keep only the header and most recent child. Back hides the child instead of
            // removing its surface, so returning/reopening needs no preference inflation.
            androidx.fragment.app.FragmentTransaction prepare = manager.beginTransaction().setReorderingAllowed(true);
            for (Fragment previous : manager.getFragments()) {
                if (previous != caller && previous.isHidden()) prepare.remove(previous);
            }
            prepare.add(R.id.settings, page, tag).hide(page).setMaxLifecycle(page, Lifecycle.State.STARTED)
                    .runOnCommit(() -> showPreparedPage(caller, page, name)).commit();
        }
        return true;
    }

    private void showPreparedPage(Fragment caller, Fragment page, String name) {
        FragmentManager manager = getChildFragmentManager();
        if (cancelPendingChild || !isAdded() || manager.isStateSaved() || !page.isAdded()) {
            childCommitPending = false;
            updatePageTitle();
            return;
        }
        manager.beginTransaction()
                .setReorderingAllowed(true)
                // The back stack changes visibility only; this scene owns one
                // interruptible surface animation, including the gesture commit.
                .hide(caller).setMaxLifecycle(caller, Lifecycle.State.STARTED)
                .show(page).setMaxLifecycle(page, Lifecycle.State.RESUMED)
                .setPrimaryNavigationFragment(page).addToBackStack(name).commit();
    }

    private void updatePageTitle() {
        if (!isAdded()) return;
        childBack.setEnabled(isCurrentScene() && (childCommitPending || getChildFragmentManager().getBackStackEntryCount() > 0));
        Fragment page = getChildFragmentManager().getPrimaryNavigationFragment();
        CharSequence title = page != null && page.getArguments() != null ? page.getArguments().getCharSequence(TITLE) : null;
        setTitle(title != null ? title : getString(R.string.settings));
        if (getView() != null) {
            androidx.appcompat.widget.Toolbar toolbar = getView().findViewById(R.id.toolbar);
            toolbar.setNavigationContentDescription(getChildFragmentManager().getBackStackEntryCount() > 0 ? "返回设置上一级" : "打开侧边栏");
        }
        if (getView() != null) getView().<androidx.appcompat.widget.Toolbar>findViewById(R.id.toolbar).setNavigationOnClickListener(this::onNavigationClick);
        if (getChildFragmentManager().getBackStackEntryCount() > 0) setNavigationIcon(R.drawable.v_arrow_left_dark_x24);
        else {
            androidx.appcompat.graphics.drawable.DrawerArrowDrawable menu = new androidx.appcompat.graphics.drawable.DrawerArrowDrawable(requireContext());
            menu.setColor(android.graphics.Color.WHITE);
            setNavigationIcon(menu);
        }
    }

    @Override public void onSceneActivated() { super.onSceneActivated(); updatePageTitle(); }

    @Override public void onHiddenChanged(boolean hidden) {
        super.onHiddenChanged(hidden);
        if (hidden) {
            stopPageMotion();
            resetSurface(backFront); backFront = null;
            if (backUnderlay != null && backUnderlay.getView() != null) {
                resetSurface(backUnderlay.getView());
                if (backUnderlay.isHidden()) backUnderlay.getView().setVisibility(View.GONE);
            }
            backUnderlay = null;
            childBack.setEnabled(false);
        } else updatePageTitle();
    }

    @Override public void onNavigationClick(View view) {
        if (childCommitPending || getChildFragmentManager().getBackStackEntryCount() > 0) backOnePage();
        else toggleDrawer(Gravity.LEFT);
    }

    @Override public void onBackPressed() {
        backOnePage();
    }

    @Override public void onDestroyView() {
        stopPageMotion();
        resetSurface(backFront); backFront = null; backUnderlay = null;
        resetSurface(retiringFront); retiringFront = null; gesturePop = false;
        childBack.setEnabled(false);
        getChildFragmentManager().removeOnBackStackChangedListener(titleListener);
        getChildFragmentManager().unregisterFragmentLifecycleCallbacks(surfaceTargets);
        super.onDestroyView();
    }

    public static void updatePreferenceTitle(Fragment page, CharSequence title) {
        for (Fragment parent = page.getParentFragment(); parent != null; parent = parent.getParentFragment()) {
            if (parent instanceof SettingsScene scene) { scene.setTitle(title); return; }
        }
        if (page.getActivity() instanceof SettingsActivity legacy) legacy.setSettingsTitle(title);
    }
}
