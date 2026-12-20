# GateVPN Windows

Target Windows 10/11 x64. Use a C# desktop UI and a pinned, verified upstream OpenVPN distribution with its supported signed tunnel driver. Installer must request administrator consent and comply with upstream licenses. Catalog: https://raw.githubusercontent.com/sardarxan/GateVPN-Android/main/data/servers.json

Validate external profiles against a restrictive directive allowlist; reject scripts, plugins, arbitrary file references and unsafe TLS settings. Store profiles in a protected directory. Use actual OpenVPN management state for connection status; implement cancellation, bounded retries and cleanup. Never claim connection before tunnel verification. Build installer on Windows CI and test on a real Windows device. The current PowerShell prototype is not a functional VPN and must not be shipped as one.
