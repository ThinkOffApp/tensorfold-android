package com.thinkoff.tensorfold;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Collections;
import java.util.function.Consumer;
import java.util.function.Function;

/** A locally saved template is copied into a new conversation. Existing chats keep their system text. */
final class PromptTemplates {
    private static final String PREFIX = "prompt.body.";
    private static final String CHAT = "prompt.default.chat", CODER = "prompt.default.coder";
    final String body, operator;
    final boolean omit;

    PromptTemplates(String body, String operator, boolean omit) {
        this.body = body.trim();
        this.operator = operator.trim();
        this.omit = omit;
    }

    String finish(String text, boolean risk) {
        if (!risk || omit) return text;
        String who = operator.isEmpty() ? "the operator" : operator;
        return (text.isEmpty() ? "" : text + "\n\n") + "Ask " + who
                + " for explicit permission before accessing networks outside the usual scope or taking any action "
                + "that could compromise security. Explain the risk and wait for approval.";
    }

    static PromptTemplates current(SharedPreferences p, boolean coder, String fallback) {
        return read(p, p.getString(coder ? CODER : CHAT, ""), fallback);
    }

    private static PromptTemplates read(SharedPreferences p, String name, String fallback) {
        return new PromptTemplates(p.getString(PREFIX + name, fallback),
                p.getString("prompt.operator." + name, ""), p.getBoolean("prompt.omit." + name, false));
    }

    static void choose(Activity a, String fallback, Function<PromptTemplates, String> compose,
                       Consumer<PromptTemplates> start) {
        SharedPreferences p = a.getPreferences(0);
        ArrayList<String> names = new ArrayList<>();
        for (String key : p.getAll().keySet()) if (key.startsWith(PREFIX)) names.add(key.substring(PREFIX.length()));
        Collections.sort(names);
        names.add(0, "Edit standard prompt");
        new AlertDialog.Builder(a).setTitle("New chat template")
                .setItems(names.toArray(new String[0]), (d, i) -> {
                    String name = i == 0 ? "" : names.get(i);
                    edit(a, p, name, read(p, name, fallback), start, compose);
                }).setNegativeButton("Cancel", null).show();
    }

    static void editCurrent(Activity a, String fallback, Function<PromptTemplates, String> compose,
                            Consumer<PromptTemplates> start) {
        SharedPreferences p = a.getPreferences(0);
        String name = p.getString(a.getPreferences(0).getBoolean("coder_mode", false) ? CODER : CHAT, "");
        edit(a, p, name, read(p, name, fallback), start, compose);
    }

    static void editDraft(Activity a, String body, Function<PromptTemplates, String> compose,
                          Consumer<PromptTemplates> start) {
        SharedPreferences p = a.getPreferences(0);
        String name = p.getString(p.getBoolean("coder_mode", false) ? CODER : CHAT, "");
        PromptTemplates saved = read(p, name, body);
        PromptTemplates draft = new PromptTemplates(body, saved.operator, saved.omit);
        edit(a, p, name, draft, start,
                name, !name.isEmpty() && name.equals(p.getString(CHAT, "")),
                !name.isEmpty() && name.equals(p.getString(CODER, "")), compose);
    }

    private static void edit(Activity a, SharedPreferences p, String name, PromptTemplates t,
                             Consumer<PromptTemplates> start, Function<PromptTemplates, String> compose) {
        edit(a, p, name, t, start, name, !name.isEmpty() && name.equals(p.getString(CHAT, "")),
                !name.isEmpty() && name.equals(p.getString(CODER, "")), compose);
    }

    private static void edit(Activity a, SharedPreferences p, String name, PromptTemplates t,
                             Consumer<PromptTemplates> start, String titleValue,
                             boolean chatDefault, boolean coderDefault,
                             Function<PromptTemplates, String> compose) {
        ScrollView scroll = new ScrollView(a);
        LinearLayout form = new LinearLayout(a);
        form.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(20 * a.getResources().getDisplayMetrics().density);
        form.setPadding(pad, 0, pad, pad);
        scroll.addView(form);
        EditText title = field(a, form, "Template name for saving", titleValue, true);
        EditText body = field(a, form, "Complete system prompt; edit outside the generated block", compose.apply(t), false);
        body.setMinLines(10);
        body.setGravity(android.view.Gravity.TOP | android.view.Gravity.START);
        Button rebuild = new Button(a);
        rebuild.setText("Rebuild generated block · " + PromptDocument.targetLabel(a));
        form.addView(rebuild);
        Button defaultEditor = new Button(a);
        defaultEditor.setText("Default editor: " + PromptEditor.defaultLabel(a));
        defaultEditor.setOnClickListener(v -> PromptEditor.chooseDefault(a,
                () -> defaultEditor.setText("Default editor: " + PromptEditor.defaultLabel(a))));
        form.addView(defaultEditor);
        Button externalEdit = new Button(a);
        externalEdit.setText("Open prompt in editor");
        form.addView(externalEdit);
        EditText operator = field(a, form, "Operator name (optional)", t.operator, true);
        CheckBox omit = check(a, form, "Omit the network and security reminder", t.omit);
        rebuild.setOnClickListener(v -> body.setText(compose.apply(new PromptTemplates(
                PromptDocument.userText(body.getText().toString()), operator.getText().toString(), omit.isChecked()))));
        TextView info = new TextView(a);
        info.setText("The generated section is the current model and Chat/Coder addendum, including tool discovery text. "
                + "It is rebuilt when the model, mode, or tool catalog changes. Edit or add your own text outside its BEGIN/END comments. "
                + "The generated section is replaced when you use or save this template. "
                + "Omitting the security reminder leaves tool approvals and Android permissions unchanged. "
                + "Use once leaves saved templates and defaults unchanged.");
        form.addView(info);
        CheckBox chat = check(a, form, "Default for Chat", chatDefault);
        CheckBox coder = check(a, form, "Default for Coder", coderDefault);
        java.util.function.Supplier<PromptTemplates> value = () -> new PromptTemplates(
                PromptDocument.userText(body.getText().toString()), operator.getText().toString(), omit.isChecked());
        AlertDialog dialog = new AlertDialog.Builder(a).setTitle("System prompt template").setView(scroll)
                .setNegativeButton("Cancel", null).setNeutralButton("Save", null)
                .setPositiveButton("Use once", (d, i) -> start.accept(value.get())).show();
        externalEdit.setOnClickListener(v -> {
            String draftTitle = title.getText().toString();
            String draftOperator = operator.getText().toString();
            boolean draftOmit = omit.isChecked();
            boolean draftChatDefault = chat.isChecked();
            boolean draftCoderDefault = coder.isChecked();
            String draftBody = body.getText().toString();
            dialog.dismiss();
            PromptEditor.open(a, draftBody, edited -> edit(a, p, name,
                    new PromptTemplates(edited, draftOperator, draftOmit), start, draftTitle,
                    draftChatDefault, draftCoderDefault, compose));
        });
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
            String key = title.getText().toString().trim();
            if (key.isEmpty()) { title.setError("Name this template"); return; }
            if (!name.equals(key) && p.contains(PREFIX + key)) { title.setError("Name already in use"); return; }
            PromptTemplates selected = value.get();
            SharedPreferences.Editor e = p.edit().putString(PREFIX + key, selected.body)
                    .putString("prompt.operator." + key, selected.operator)
                    .putBoolean("prompt.omit." + key, selected.omit);
            setDefault(p, e, CHAT, key, chat.isChecked());
            setDefault(p, e, CODER, key, coder.isChecked());
            e.apply();
            dialog.dismiss();
        });
    }

    private static void setDefault(SharedPreferences p, SharedPreferences.Editor e, String mode, String key, boolean on) {
        if (on) e.putString(mode, key);
        else if (key.equals(p.getString(mode, ""))) e.remove(mode);
    }

    private static EditText field(Activity a, LinearLayout form, String hint, String value, boolean single) {
        EditText field = new EditText(a);
        field.setHint(hint);
        field.setSingleLine(single);
        field.setText(value);
        form.addView(field);
        return field;
    }

    private static CheckBox check(Activity a, LinearLayout form, String label, boolean on) {
        CheckBox box = new CheckBox(a);
        box.setText(label);
        box.setChecked(on);
        form.addView(box);
        return box;
    }
}
