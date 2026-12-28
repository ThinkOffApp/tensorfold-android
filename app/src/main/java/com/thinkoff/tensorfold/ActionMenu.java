package com.thinkoff.tensorfold;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.TextView;

/** Leading icons share the label's tint. Each action stays one accessible, wrapping menu row. */
final class ActionMenu extends ArrayAdapter<String> {
    private final int[] icons;

    ActionMenu(Context context, String[] labels, int... icons) {
        super(context, android.R.layout.simple_list_item_1, labels);
        if (icons.length != labels.length) throw new IllegalArgumentException("Missing menu icon");
        this.icons = icons;
    }

    @Override public View getView(int position, View recycled, ViewGroup parent) {
        TextView row = (TextView) super.getView(position, recycled, parent);
        float density = row.getResources().getDisplayMetrics().density;
        int size = Math.round(24 * density);
        Drawable icon = getContext().getDrawable(icons[position]).mutate();
        icon.setTintList(row.getTextColors());
        icon.setBounds(0, 0, size, size);
        row.setCompoundDrawablesRelative(icon, null, null, null);
        row.setCompoundDrawablePadding(Math.round(16 * density));
        row.setSingleLine(false);
        row.setEllipsize(null);
        row.setMinHeight(Math.round(48 * density));
        row.setLayoutParams(new android.widget.AbsListView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return row;
    }
}
