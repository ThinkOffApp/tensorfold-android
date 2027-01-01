package com.thinkoff.tensorfold;

/** For the tests on the computer: the real one is made by the build. The community's address comes from the test. */
public final class BuildConfig {
    static final boolean DEBUG = true, PENDANT_REMOTE = false, BRIDGES_FREE = false, PREMIUM_REAL = false, SLACK_SEARCH = false, GOOGLE_ACCOUNTS = true, SLACK = true, OUTLOOK = true;
    static final int VERSION_CODE = 85;
    static final String VERSION_NAME = "test", APPLICATION_ID = "com.thinkoff.tensorfold", FLAVOR = "github", BUILD_TYPE = "debug", SLACK_CLIENT_ID = "", SEARCH_BASE = "";
    static final String COMMUNITY_URL = System.getProperty("community", "");
}
