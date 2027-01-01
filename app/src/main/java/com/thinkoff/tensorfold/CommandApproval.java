package com.thinkoff.tensorfold;

import android.app.Activity;
import android.app.AlertDialog;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.function.BiConsumer;

/** The original approval stays pending on cancel. Only the caller can commit a grant. */
final class CommandApproval {
    static AlertDialog show(Activity activity, CommandRules rules, CommandRules.Request request,
                            BiConsumer<String, Boolean> approve) {
        AlertDialog.Builder builder = new AlertDialog.Builder(activity);
        LinearLayout column = new LinearLayout(builder.getContext());
        column.setOrientation(LinearLayout.VERTICAL);
        int inset = Math.round(20 * activity.getResources().getDisplayMetrics().density);
        column.setPadding(inset, 0, inset, 0);
        TextView help = new TextView(column.getContext());
        help.setText("Applies to " + ToolApproval.shownTool(request.tool).text + " in this chat. "
                + "Clear the field to allow any command.\n\n"
                + (request.suggestion().isEmpty()
                ? "This request is too complex for a pattern. Cancel and allow once to limit access."
                : "Match the full command. Use one * per argument, as in git diff src/*.java. "
                + "Keep the program, flags and number of arguments fixed. "
                + "Only trust commands and scripts you control."));
        column.addView(help);
        EditText pattern = new EditText(column.getContext());
        pattern.setHint("Any command");
        pattern.setContentDescription("Command pattern");
        pattern.setSingleLine(false);
        pattern.setHorizontallyScrolling(false);
        pattern.setText(request.suggestion());
        column.addView(pattern);
        TextView warning = new TextView(column.getContext());
        warning.setVisibility(View.GONE);
        warning.setText("This tool will be able to run ANY command without asking again in this chat. "
                + "It may delete files, read secrets or send data outside your device, including files outside your project. "
                + "Untrusted text can trick the model into doing this. Cancel unless you accept that risk.");
        column.addView(warning);
        ScrollView scroll = new ScrollView(column.getContext());
        scroll.addView(column);
        AlertDialog dialog = builder.setTitle("Always allow in this chat").setView(scroll)
                .setNegativeButton("Cancel", null).setPositiveButton("Save and allow", null).show();
        android.widget.Button save = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        save.setFilterTouchesWhenObscured(true);
        save.setOnClickListener(v -> {
            String value = pattern.getText().toString();
            if (!request.matches(value)) {
                pattern.setError("Match this entire command or clear the field");
                return;
            }
            boolean confirmed = warning.getVisibility() == View.VISIBLE;
            if (rules.needsWarning(value) && !confirmed) {
                dialog.setTitle("Allow unrestricted execution?");
                help.setVisibility(View.GONE);
                pattern.setVisibility(View.GONE);
                warning.setVisibility(View.VISIBLE);
                scroll.scrollTo(0, 0);
                save.setText("Allow any command");
                dialog.getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus();
                return;
            }
            dialog.dismiss();
            approve.accept(value, confirmed);
        });
        return dialog;
    }
}
