/*
 * Copyright (C) 2015 Hippo Seven
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.hippo.view;

import android.animation.Animator;
import android.animation.ObjectAnimator;
import android.view.View;

import com.hippo.lib.yorozuya.SimpleAnimatorListener;

public class ViewTransition {

    private static final long ANIMATE_TIME = 300L;

    private final View[] mViews;

    private int mShownView = -1;

    private Animator mAnimator1;
    private Animator mAnimator2;

    private OnShowViewListener mOnShowViewListener;

    public ViewTransition(View... views) {
        if (views.length < 2) {
            throw new IllegalStateException("You must pass view to ViewTransition");
        }
        for (View v : views) {
            if (v == null) {
                throw new IllegalStateException("Any View pass to ViewTransition must not be null");
            }
        }

        mViews = views;
        showView(0, false);
    }

    public void setOnShowViewListener(OnShowViewListener listener) {
        mOnShowViewListener = listener;
    }

    public int getShownViewIndex() {
        return mShownView;
    }

    public boolean showView(int shownView) {
        return showView(shownView, true);
    }

    public boolean showView(int shownView, boolean animation) {
        if (shownView < 0 || shownView >= mViews.length) throw new IndexOutOfBoundsException("Invalid content target " + shownView);
        if (mShownView == shownView) return false;
        int previous = mShownView;
        mShownView = shownView;
        if (mAnimator1 != null) { mAnimator1.cancel(); mAnimator1 = null; }
        if (mAnimator2 != null) { mAnimator2.cancel(); mAnimator2 = null; }
        for (int i = 0; i < mViews.length; i++) {
            mViews[i].animate().cancel();
            mViews[i].setVisibility(i == shownView ? View.VISIBLE : View.GONE);
            mViews[i].setAlpha(1f);
        }
        View target = mViews[shownView];
        if (animation) {
            ObjectAnimator entrance = ObjectAnimator.ofFloat(target, View.ALPHA, .85f, 1f);
            entrance.setDuration(120);
            mAnimator2 = entrance;
            entrance.addListener(new SimpleAnimatorListener() {
                @Override public void onAnimationEnd(Animator animator) {
                    if (mAnimator2 == animator) mAnimator2 = null;
                }
            });
            entrance.start();
        }
        if (mOnShowViewListener != null && previous >= 0) mOnShowViewListener.onShowView(mViews[previous], target);
        return true;
    }

    public interface OnShowViewListener {
        void onShowView(View hiddenView, View shownView);
    }
}
