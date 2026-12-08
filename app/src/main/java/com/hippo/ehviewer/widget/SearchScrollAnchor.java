package com.hippo.ehviewer.widget;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;

/** Scroll geometry for the Compose toolbar, without a second editor or search hierarchy. */
public final class SearchScrollAnchor extends View {
    public interface OffsetListener { void onOffset(int offset); }
    private OffsetListener listener;

    public SearchScrollAnchor(Context context, AttributeSet attrs) { super(context, attrs); }
    public void setOffsetListener(OffsetListener value) { listener = value; }

    @Override public void setTranslationY(float value) {
        super.setTranslationY(value);
        if (listener != null) listener.onOffset(Math.round(value));
    }
}
