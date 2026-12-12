# Contributing

Open an issue for each feature or bug. Include the expected behavior, the Burp and extension versions, and a sanitized example where it helps. Use synthetic or redacted evidence in this public repository.

For a change, link the issue in the pull request, describe the observable behavior, note relevant design decisions, and run `mvn -B verify`. Update the changelog for user-visible changes and the architecture notes when data flow, retention or external interfaces change.

## Manual Burp smoke test

1. In an authorized environment, use two benign local test origins and add just one of them to Burp's Target scope. Browse each through Burp Proxy.
2. Load the JAR. Open **Scope Review > Capture** and import the site map. Confirm only the scoped origin appears. Import again and confirm it replaces the imported snapshot.
3. Start live capture. Browse both origins again. Confirm only the scoped request appears and its response status updates. Browse a URL with a harmless query and confirm the table path omits it.
4. Pause live capture and make another request. Confirm new rows stop appearing. Change scope and verify the table clears. Resume and confirm the new scope is applied.
5. In **MCP**, check an authorized JSON-response Streamable HTTP server. Verify the result reports the negotiated revision and, if tools are advertised, the first-page tool count. Verify the server log contains only connection-check messages.
6. Unload the extension in Burp and verify the **Scope Review** tab is removed.

The Maven suite checks capture correlation, eviction, invalidation and MCP lifecycle against a loopback fixture. Run the smoke test for Burp desktop releases you intend to support.
