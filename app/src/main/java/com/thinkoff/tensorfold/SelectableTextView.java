package com.thinkoff.tensorfold;

import android.content.Context;
import android.text.SpannableStringBuilder;
import android.view.ActionMode;
import android.view.Menu;
import android.view.MenuItem;
import android.widget.TextView;

/** Text that stays copyable while a live response is being replaced with newer stream output. */
public final class SelectableTextView extends TextView {
    private boolean selectionActionOpen;
    private CharSequence deferredText;

    public SelectableTextView(Context context) {
        super(context);
        initialize();
    }

    public SelectableTextView(Context context, android.util.AttributeSet attrs) {
        super(context, attrs);
        initialize();
    }

    public SelectableTextView(Context context, android.util.AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        initialize();
    }

    private void initialize() {
        setTextIsSelectable(true);
        setCustomSelectionActionModeCallback(new ActionMode.Callback() {
            @Override public boolean onCreateActionMode(ActionMode mode, Menu menu) {
                selectionActionOpen = true;
                return true;
            }

            @Override public boolean onPrepareActionMode(ActionMode mode, Menu menu) { return false; }

            @Override public boolean onActionItemClicked(ActionMode mode, MenuItem item) {
                // Let the system handle localized Copy and Select all actions.
                return false;
            }

            @Override public void onDestroyActionMode(ActionMode mode) {
                selectionActionOpen = false;
                if (deferredText != null) {
                    CharSequence latest = deferredText;
                    deferredText = null;
                    SelectableTextView.super.setText(latest, BufferType.NORMAL);
                }
            }
        });
    }

    @Override public void setText(CharSequence text, BufferType type) {
        if (selectionActionOpen) {
            deferredText = text == null ? "" : new SpannableStringBuilder(text);
            return;
        }
        super.setText(text, type);
    }

    @Override public void append(CharSequence text, int start, int end) {
        if (selectionActionOpen) {
            SpannableStringBuilder latest = new SpannableStringBuilder(
                    deferredText == null ? getText() : deferredText);
            latest.append(text, start, end);
            deferredText = latest;
            return;
        }
        super.append(text, start, end);
    }
}
