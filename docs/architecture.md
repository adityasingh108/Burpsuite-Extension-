# Architecture

| Component | Responsibility |
| --- | --- |
| `BugBountyExtension` | Wires Montoya handlers, filters requests by Burp scope, projects requests into local metadata and imports the site map. |
| `CaptureStore` | Keeps independent bounded live and imported collections, correlates live response status by Montoya message ID and invalidates pending imports when scope changes. |
| `ReviewPanel` | Displays sortable metadata with an origin filter and runs imports and MCP checks off the Swing event dispatch thread. |
| `TargetsPanel` | Groups the active manual list or fictional examples by host and displays the selected origins, ports and counts. |
| `ManualTargets` | Validates text input and normalizes HTTP(S) origins and optional manual counts. |
| `SkillsPanel` | Imports selected documents in a background worker and shows local, read-only text previews. |
| `SkillDocument` | Validates UTF-8 files and JSON syntax, keeps one entry per normalized path and applies each batch atomically. |
| `ReviewWorkbench` | Reviews filtered capture or attached metadata and manages checklists, notes, model drafts, and local exports. |
| `PassiveReview` | Converts retained rows into aggregate coverage and passive observations. |
| `ReportClient` | Requests a fixed report draft from a configured Chat Completions provider using only aggregate counts. |
| `McpClient` | Opens a short-lived Streamable HTTP session, checks advertised tool availability and attempts session teardown if the server assigned an ID. |

## Manual target directory

The directory accepts up to 1,000 entries and 300,000 characters per list. The parser strips default ports, normalizes host case and rejects duplicate origins, user information, paths beyond the root, query strings and fragments. A validation error identifies the offending line and preserves the prior list. Only the active view contributes to host totals. The editor, tree and theme are local to the panel lifecycle. The directory operates independently of capture, MCP and model drafts.

## Capture semantics

- Capture starts paused. Pausing stops admission of new live requests. Responses for previously captured requests can still update those rows.
- Burp's suite-wide scope applies before a request becomes a row. Site map import, Proxy history import, and context-menu attachments each replace the previous snapshot for their source. The same request can appear in multiple sources, with each row labeled accordingly.
- The observed timestamp marks when the extension saw or imported the entry. A blank status means a matching response has yet to be observed or the site map entry has no response.
- The extension applies caps to stored rows and to displayed path lengths. The capture store never receives raw URLs, header values or bodies. Burp independently manages its own project data.
- Clear and scope change invalidate an import in progress. Unloading releases the UI and capture buffers.

## MCP compatibility

The check requests protocol revision 2025-11-25 and accepts 2025-06-18 and 2025-03-26 when negotiated. Configure a Streamable HTTP endpoint that replies to requests with `application/json`. SSE response streams, stdio, interactive OAuth and MCP revisions published after 2025-11-25 are outside this first implementation. An optional bearer token is held for the active check and cleared from the field when a check starts. HTTPS uses the Java runtime's TLS verification. The client connects directly and redirects are disabled.

The check sends `initialize`, `notifications/initialized` and, where advertised, one `tools/list`. An assigned session is closed on a best-effort basis. The capture store is independent of the MCP client. The UI reports a tool count and indicates when the server advertised another page.

## Safe extension points

Model drafting consumes only numeric aggregates derived from filtered capture or attached metadata. It uses a user-selected provider, a fixed report prompt, and an analyst confirmation. It sends zero target identifiers, paths, request or response messages, notes, or checklist content. Provider text remains a draft in the workbench. Reports, notes, and checklist progress are session-local unless explicitly exported to a user-selected new file.
