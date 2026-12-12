# Architecture

| Component | Responsibility |
| --- | --- |
| `ScopeReviewExtension` | Wires Montoya handlers, filters requests by Burp scope, projects requests into local metadata and imports the site map. |
| `CaptureStore` | Keeps independent bounded live and imported collections, correlates live response status by Montoya message ID and invalidates pending imports when scope changes. |
| `ReviewPanel` | Displays sortable metadata with an origin filter and runs imports and MCP checks off the Swing event dispatch thread. |
| `McpClient` | Opens a short-lived Streamable HTTP session, checks advertised tool availability and attempts session teardown if the server assigned an ID. |

## Capture semantics

- Capture starts paused. Pausing stops admission of new live requests. Responses for previously captured requests can still update those rows.
- Burp's suite-wide scope applies before a request becomes a row. Site map import replaces the previous imported snapshot. Live and imported observations of the same request can appear as two rows and are labeled by source.
- The observed timestamp marks when the extension saw or imported the entry. A blank status means a matching response has yet to be observed or the site map entry has no response.
- The extension applies caps to stored rows and to displayed path lengths. The capture store never receives raw URLs, header values or bodies. Burp independently manages its own project data.
- Clear and scope change invalidate an import in progress. Unloading releases the UI and capture buffers.

## MCP compatibility

The check requests protocol revision 2025-11-25 and accepts 2025-06-18 and 2025-03-26 when negotiated. Configure a Streamable HTTP endpoint that replies to requests with `application/json`. SSE response streams, stdio, interactive OAuth and MCP revisions published after 2025-11-25 are outside this first implementation. An optional bearer token is held for the active check and cleared from the field when a check starts. HTTPS uses the Java runtime's TLS verification. The client connects directly and redirects are disabled.

The check sends `initialize`, `notifications/initialized` and, where advertised, one `tools/list`. An assigned session is closed on a best-effort basis. The capture store is independent of the MCP client. The UI reports a tool count and indicates when the server advertised another page.

## Safe extension points

Local review should consume the projected metadata or purpose-built, reviewed summaries. A future assistant integration could handle deduplication and remediation drafts from analyst-selected findings. Keep the network-facing MCP connection separate from capture and require analysts to preview any data selected for handoff.
