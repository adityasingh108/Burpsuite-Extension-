# Burp Scope Review

A Java extension for reviewing requests from Burp Suite’s **Target > Site map** and following new HTTP traffic within Burp’s suite-wide Target scope. A separate MCP tab checks whether a configured Model Context Protocol server is reachable and advertises tools.

## Build and load

Use JDK 17 or newer and Maven 3.9.

```sh
mvn -B verify
```

In Burp, open **Extensions > Installed > Add**, set **Extension type** to **Java**, and select `target/burp-scope-review-0.1.0.jar`. The extension is compiled against Montoya 2025.12. Use a Burp release with a compatible Montoya API. GitHub Actions also packages the JAR on successful builds.

## Use the extension

1. Add the intended application or URL prefix to Burp’s Target scope.
2. Open **Scope Review > Capture**. Select **Import site map** to take a snapshot of existing in-scope entries. The import uses the entire site map and Burp’s current scope rules.
3. Select **Start live capture** to follow subsequent in-scope HTTP requests. The extension fills in each retained request’s status when Burp receives a matching response.
4. Enter a hostname or origin in **Origin contains** and press Enter or click **Filter** to narrow the table. Click any column header to sort. **Clear capture** discards the current rows. Changing Burp’s scope also clears the rows.
5. To check an MCP server, open **Scope Review > MCP**, enter its endpoint and optional bearer token, then click **Check connection**. Use HTTPS for remote endpoints. A local endpoint can use a numeric loopback HTTP URL such as `http://127.0.0.1:8765/mcp`.

The capture table keeps up to 2,000 imported rows and the latest 2,000 live rows in memory. It stores the origin, HTTP method, path without the query string, source, observation time and response status. Paths can contain sensitive identifiers. The MCP check sends the handshake and requests the first page of tool metadata. Capture data stays in Burp.

## Project references

- [Architecture and operating limits](docs/architecture.md)
- [Manual smoke test and contribution workflow](CONTRIBUTING.md)
- [Feature roadmap](docs/roadmap.md)
- [Changelog](CHANGELOG.md)
- [PortSwigger extension guide](https://portswigger.net/burp/documentation/desktop/extend-burp/extensions/creating/first-extension)
- [MCP 2025-11-25 Streamable HTTP transport](https://modelcontextprotocol.io/specification/2025-11-25/basic/transports)
