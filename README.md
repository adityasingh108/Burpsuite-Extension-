# Burp Scope Review

A single Java extension for bringing Target Site map, Proxy history, live HTTP capture, analyst review, report drafting, and connection settings into one Burp tab. All capture sources respect Burp’s suite-wide Target scope.

## Build and load

Use JDK 17 or newer and Maven 3.9.

```sh
mvn -B verify
```

In Burp, open **Extensions > Installed > Add**, set **Extension type** to **Java**, and select `target/burp-scope-review-0.2.0.jar`. The extension is compiled against Montoya 2025.12. Use a Burp release with a compatible Montoya API. GitHub Actions also packages the JAR on successful builds.

## Use the extension

1. Add the intended application or URL prefix to Burp’s Target scope.
2. In **Scope Review > Capture**, import the Site map or Proxy history, then start live capture. Select a row and click **Use selected origin** to lock the view to that origin. From a Burp request selection, choose **Attach metadata to Scope Review** to bring those in-scope observations into the workbench.
3. In **Review**, choose filtered capture or attached selection and run a passive review. The workbench summarizes observed route coverage, cleartext traffic, 5xx responses, and requests with no recorded response. Use the checklist and analyst notes to track follow-up. You can load a UTF-8 text checklist with one item per line.
4. To draft a summary, coverage note, or remediation note, configure a compatible Chat Completions endpoint and model in **Settings > Model provider**. Then use **Review > Model draft** and confirm the aggregate counts before sending. Use **Export text report** to save observations, checklist state, analyst notes, and any model draft to a new text file.
5. To check an MCP server, use **Settings > MCP connection**, enter its endpoint and optional bearer token, then click **Check connection**. Remote endpoints use HTTPS. A local endpoint can use numeric loopback HTTP, such as `http://127.0.0.1:8765/mcp`.

The table retains up to 2,000 rows each from the Site map, Proxy history, and live capture, plus up to 200 from an attached selection. It stores origin, HTTP method, path without the query string, source, observation time, and response status in memory. Multiple sources may contain the same exchange. Paths can contain sensitive identifiers. Clearing capture or changing Burp’s scope clears the current review and notes. API keys last for the open extension session. The model receives only aggregate counts for the selected report type. MCP checks send protocol and capability requests only.

## Project references

- [Architecture and operating limits](docs/architecture.md)
- [Manual smoke test and contribution workflow](CONTRIBUTING.md)
- [Feature roadmap](docs/roadmap.md)
- [Changelog](CHANGELOG.md)
- [PortSwigger extension guide](https://portswigger.net/burp/documentation/desktop/extend-burp/extensions/creating/first-extension)
- [MCP 2025-11-25 Streamable HTTP transport](https://modelcontextprotocol.io/specification/2025-11-25/basic/transports)
