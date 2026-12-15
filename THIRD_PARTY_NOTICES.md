# Third-Party Notices

NightLegion includes UI code adapted from the following BSD 2-Clause licensed RuneLite plugins.

## Live On Clan

Source: https://github.com/MilicoOSRS/live-on-clan

BSD 2-Clause License

Copyright (c) 2026, Live On contributors
All rights reserved.

Redistribution and use in source and binary forms, with or without
modification, are permitted provided that the following conditions are met:

1. Redistributions of source code must retain the above copyright notice, this
   list of conditions and the following disclaimer.

2. Redistributions in binary form must reproduce the above copyright notice,
   this list of conditions and the following disclaimer in the documentation
   and/or other materials provided with the distribution.

THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS"
AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE
IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE
DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT HOLDER OR CONTRIBUTORS BE LIABLE
FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL
DAMAGES (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR
SERVICES; LOSS OF USE, DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER
CAUSED AND ON ANY THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY,
OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE
OF THIS SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.

## RaidMates

Source: https://github.com/JustMippie/raidmates

BSD 2-Clause License

Copyright (c) 2026, Just_Mippie
All rights reserved.

Redistribution and use in source and binary forms, with or without
modification, are permitted provided that the following conditions are met:

1. Redistributions of source code must retain the above copyright notice, this
   list of conditions and the following disclaimer.

2. Redistributions in binary form must reproduce the above copyright notice,
   this list of conditions and the following disclaimer in the documentation
   and/or other materials provided with the distribution.

THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS"
AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE
IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE
DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT HOLDER OR CONTRIBUTORS BE LIABLE
FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL
DAMAGES (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR
SERVICES; LOSS OF USE, DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER
CAUSED AND ON ANY THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY,
OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE
OF THIS SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.

## Reval Clan

The RuneLite client structure, shell, screens, styling, interaction behavior,
settings, profile cards, ranks, point sources, events, competitions, diaries,
notifiers, sync systems, icons and related public behavior are adapted from commit
`6033d3188b18d34f4bd4c28e6cf7986c8b95f0f9`.

The scoped Collection Log, canonical/replacement item IDs, collection-log sync,
pet notifications, account/points models, profile categories, Points Log and
item/pet sprite paths use Reval commit
`179faa521b14e4541151effd0f5d28f12ec89597` as their canonical implementation.
NightLegion retains its branding, transport/authentication, backend and point
values, with narrowly documented data-mapping adaptations. This provenance
supplements the historical port above; it does not attribute unrelated
NightLegion functionality to the newer commit.

Source: https://github.com/revalOSRS/reval-cc-plugin

BSD 2-Clause License

Copyright (c) 2025, Lightroom
All rights reserved.

Redistribution and use in source and binary forms, with or without
modification, are permitted provided that the following conditions are met:

1. Redistributions of source code must retain the above copyright notice, this
   list of conditions and the following disclaimer.

2. Redistributions in binary form must reproduce the above copyright notice,
   this list of conditions and the following disclaimer in the documentation
   and/or other materials provided with the distribution.

THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS"
AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE
IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE
DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT HOLDER OR CONTRIBUTORS BE LIABLE
FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL
DAMAGES (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR
SERVICES; LOSS OF USE, DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER
CAUSED AND ON ANY THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY,
OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE
OF THIS SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.

Reval's collection-log and state-sync paths also retain upstream BSD-2-Clause
work from TempleOSRS (Copyright 2022, SMaloney2017) and Dink (Copyright 2022,
Jake Barter and pajlads). Their complete license terms are the same BSD
2-Clause terms printed above.

Exact upstream license texts are preserved in `LICENSES/reval-LICENSE.txt`,
`LICENSES/templeOSRS-LICENSE.txt` and `LICENSES/dink-LICENSE.txt`. These files and
this notice are also included under `META-INF` in the plugin JAR.

`CollectionLogSyncButton.java` also retains Reval's source attribution:
"Portions of this file are derived from or inspired by the RuneProfile plugin",
"Copyright (c) RuneProfile", "Licensed under the BSD 2-Clause License".
The BSD 2-Clause conditions and disclaimer printed above apply to that
attribution as identified by the upstream source.

## Reval Clan plugin

Source: https://github.com/revalOSRS/reval-cc-plugin

NightLegion is a fork of the Reval Clan plugin (package `com.revalclan`); the root
`LICENSE` carries Reval's BSD 2-Clause notice (Copyright (c) 2025, Lightroom). The 2.1
release also ports fixes from Reval releases 2.21.3 to 2.29.0 (upstream commit
002420f): pet broadcast templates, session persistence off the client thread,
world-hop level and session handling, Fractured Archive practice gating, raid party
metadata and collection-log broadcast marking. No Reval artwork, branding or backend
code is included.
