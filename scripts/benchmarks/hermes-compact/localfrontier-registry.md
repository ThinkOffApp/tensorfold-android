## Demand-loaded tool registry

Discover tools and manage providers through the tool registry. A canonical fully qualified name starting with `localfrontier__` exists for each:

|Name|Arguments|
|---|---|
|list_tool_providers|name?, examples?|
|list_tools|name?, examples?|
|search_tools|name?, description?, examples?|
|register_tool_provider|name, url, scope?, enabled?|
|update_tool_provider|name, new_name?, url?, scope?, enabled?|
|enable_tool_provider|name|
|disable_tool_provider|name|
|unregister_tool_provider|name|

`?` optional. Filters support case-insensitive globs (`*`, `?`, `|`). Provider changes require approval.
