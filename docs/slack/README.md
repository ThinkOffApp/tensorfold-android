# LocalFrontier Slack bridge

Both clients connect directly to Slack as the signed-in user. They use the [PKCE flow](https://docs.slack.dev/authentication/using-pkce/) and [Real-time Search API](https://docs.slack.dev/apis/web-api/real-time-search-api/). An internal app is for its own workspace. Wider distribution requires Marketplace eligibility. This is a private-chat client integration. It does not create an assistant bot in Slack.

## Registration and release

- Import [manifest.json](manifest.json) as a **new internal Slack app** in the intended test workspace. Review permissions before authorizing. The manifest enables PKCE and registers `localfrontier://slack`. Enabling PKCE is a one-way change in the console.
- Only a public Client ID is needed. Supply it with the Android Gradle property `-PSLACK_CLIENT_ID` or environment variable of the same name. Supply the iOS build setting `SLACK_CLIENT_ID`. Builds without it report that workspace setup is pending. Never add a client secret or a user token to the project.
- Open Settings, choose Slack, then Connect Slack in a Premium account. Slack controls access to private channels and direct messages. Turn on Phone tools and start a fresh private chat. Search a synthetic test message, open the matching result, confirm denial in room mode, then disconnect and check revoked access. If revocation cannot be confirmed, remove access in Slack too.
- Slack sends short-lived access credentials and rotating refresh credentials. The app stores the pair in iOS Keychain or encrypted with Android Keystore. It keeps up to five recent results in memory for follow-up reads. Reads expire after five minutes. The resulting chat answer can remain in history.
- Android signing and billing use the Play edition. GitHub and control builds have no Slack callback or settings row. Both phones require users to authorize their own workspace connection.

## Search or sending only

Slack allows the Real-time Search API only to apps in its Marketplace and to a workspace's own internal apps. With public distribution turned on, people in other workspaces can connect but only send. Build the Android app for them with `-PSLACK_SEARCH=0` (Gradle property or environment variable, default `1`): it asks only for `chat:write`, offers the model only `slack_send`, and promises sending only. For such a Slack app, leave the `search:read.*` scopes out of the manifest too.

Sending calls `chat.postMessage` as the signed-in user and nothing else. It needs `chat:write` and looks up no channels and no people, so a typed name (`#team`) goes to Slack as it is. The user must be a member of that channel, or Slack refuses with `not_in_channel` or `channel_not_found`. A direct message needs its ID, not a person's name.

## Verification

Android builds were compiled offline with a synthetic client ID, including all three debug editions and Play release Java. Run `sh scripts/test-voice-text.sh` to include all Slack checks. The script finds org.json 20240303 in the Gradle or Maven cache. For a standalone jar, set `JSON_JAR` to its path. The iPhone generic unsigned build linked. The AgentCore test suite passed all 41 tests including five Slack tests. Fixtures cover PKCE, forged callbacks, token rotation, search and read limits, and tool availability. They do not prove workspace consent, live search, billing, or device operation.
