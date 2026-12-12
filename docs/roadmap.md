# Roadmap

| Priority | Feature | Acceptance criteria |
| --- | --- | --- |
| In 0.2.0 | Exact origin filter | Select an observed row and lock the view to its origin. |
| In 0.2.0 | Coverage summary | Count distinct origin, method, and path combinations and show 5xx and unanswered observation counts. |
| In 0.2.0 | Local passive review | Show cleartext transport, 5xx status, and missing responses as observations with review context. |
| Next | Response header policies | Evaluate analyst-defined presence rules against evidence that is kept local. |
| Later | Analyst notes and finding deduplication | Attach a note to an observed route, group duplicates and keep unresolved candidates distinct from analyst-confirmed findings. |
| Later | Reviewed report export | Preview and redact selected findings before exporting them to Markdown or JSON. |
| Later | Assistant-supported reporting | Use analyst-approved, redacted findings for remediation drafts, ownership suggestions and evidence summaries. |
| Later | Wider MCP compatibility | Add fixtures for event-stream responses and evaluate support for newer negotiated protocol revisions. |

Track each item in a GitHub Issue. Record design changes in the architecture notes and user-visible changes in the changelog. Link implementation PRs to the issue they address.
