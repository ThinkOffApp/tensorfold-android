package com.thinkoff.tensorfold;

import android.app.Activity;
import android.os.Bundle;

/** Only a waiting sign-in (kept ten minutes) with the exact redirect and state may finish. */
public final class SlackCallbackActivity extends Activity {
    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        String url = getIntent().getDataString();
        setIntent(new android.content.Intent());
        if (saved == null && url != null) SlackConnection.callback(getApplicationContext(),url);
        finish();
    }
}
