package com.thinkoff.tensorfold;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.text.Selection;
import android.text.Spannable;
import android.text.SpannableStringBuilder;
import android.view.ActionMode;
import android.view.Menu;
import android.view.MenuItem;
import android.widget.TextView;

/** Text that stays copyable while a live response is being replaced with newer stream output. */
final class SelectableTextView extends TextView {
    private static final int COPY = 1;
    private static final int SELECT_ALL = 2;
    private boolean selectionActionOpen;
    private CharSequence deferredText;

    SelectableTextView(Context context) {
        super(context);
        initialize();
    }

    SelectableTextView(Context context, android.util.AttributeSet attrs) {
        super(context, attrs);
        initialize();
    }

    SelectableTextView(Context context, android.util.AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        initialize();
    }

    private void initialize() {
        setTextIsSelectable(true);
        setCustomSelectionActionModeCallback(new ActionMode.Callback() {
            @Override public boolean onCreateActionMode(ActionMode mode, Menu menu) {
                selectionActionOpen = true;
                menu.add(0, COPY, 0, "Copy").setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM);
                menu.add(0, SELECT_ALL, 1, "Select all").setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
                return true;
            }

            @Override public boolean onPrepareActionMode(ActionMode mode, Menu menu) { return false; }

            @Override public boolean onActionItemClicked(ActionMode mode, MenuItem item) {
                if (item.getItemId() == SELECT_ALL) {
                    Selection.selectAll((Spannable) getText());
                    return true;
                }
                if (item.getItemId() == COPY) {
                    int start = getSelectionStart();
                    int end = getSelectionEnd();
                    if (start >= 0 && end >= 0 && start != end) {
                        int low = Math.min(start, end);
                        int high = Math.max(start, end);
                        ClipboardManager clipboard = (ClipboardManager) getContext()
                                .getSystemService(Context.CLIPBOARD_SERVICE);
                        if (clipboard != null) clipboard.setPrimaryClip(ClipData.newPlainText(
                                "Selected text", getText().subSequence(low, high)));
                    }
                    mode.finish();
                    return true;
                }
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
