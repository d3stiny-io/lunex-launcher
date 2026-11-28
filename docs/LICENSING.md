# Licensing

Lunex is licensed under LGPL-3.0-or-later. See `LICENSE`.

## Audit so far

| Upstream | License | Used in Lunex today? |
| --- | --- | --- |
| PojavLauncher (archived) | LGPL-3.0 | No |
| GL4ES | MIT (per third-party listing) | No |
| OpenJDK (Android ports) | GPLv2 with Classpath Exception (per listing) | No |
| LWJGL3 | BSD-3-Clause (per listing) | No |
| LWJGLX | unknown (per listing) | No |
| bhook | MIT (per listing) | No |
| Horizon | LGPL-3.0-or-later (some MIT legacy) | No |

Rows marked "per listing" come from an aggregator page and must be checked
against each upstream repository before anything is bundled.

## Decision

LGPL-3.0-or-later was chosen. It is compatible with reusing Pojav-derived code
and with Horizon's license. Each third-party file must still be checked against
its own license before it is added.

Minecraft game files are never redistributed. Bedrock and Cinnabar are not
bundled.
