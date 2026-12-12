# Roadmap

| Priority | Feature | Acceptance criteria |
| --- | --- | --- |
| Next | Exact target selection | An analyst can choose an origin from imported entries and lock the view to it. Capture still respects Burp scope. |
| Next | Coverage summary | Group observed requests by origin, path and method, and show status distribution and routes with no observed response. |
| Next | Local passive policy review | Flag observed cleartext transport or missing expected response headers as review candidates and show the basis for each observation. |
| Later | Analyst notes and finding deduplication | Attach a note to an observed route, group duplicates and keep unresolved candidates distinct from analyst-confirmed findings. |
| Later | Reviewed report export | Preview and redact selected findings before exporting them to Markdown or JSON. |
| Later | Assistant-supported reporting | Use analyst-approved, redacted findings for remediation drafts, ownership suggestions and evidence summaries. |
| Later | Wider MCP compatibility | Add fixtures for event-stream responses and evaluate support for newer negotiated protocol revisions. |

Track each item in a GitHub Issue. Record design changes in the architecture notes and user-visible changes in the changelog. Link implementation PRs to the issue they address.
