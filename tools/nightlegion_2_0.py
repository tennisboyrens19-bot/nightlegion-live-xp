"""NightLegion 2.0 runtime additions, pinned for the upstream-parity gate.

reval_source.py proves the client is the pinned upstream Reval source plus
listed adaptations and rejects anything else. 2.0 adds NightLegion-owned files
and changes a few upstream files. Each one is pinned here by the SHA-256 of
its LF-normalised content with the reason, so any other edit still fails CI.

After a reviewed change to one of these files, re-pin with:
    python tools/nightlegion_2_0.py --pin
and commit the updated hashes together with the change.
"""
from __future__ import annotations

import hashlib
import json
import pathlib
import re
import sys

JAVA = 'src/main/java/com/revalclan/'
ROOT = pathlib.Path(__file__).resolve().parents[1]

# NightLegion-owned files that have no upstream counterpart.
OWNED_REASONS = {
    JAVA + 'delivery/DeliveryOutbox.java': 'Durable, account-scoped activity delivery with backoff (persist-first, Filepath only).',
    JAVA + 'delivery/DeliveryOutcome.java': 'Retry/auth/reject classification of relay responses.',
    JAVA + 'delivery/OutboxEntry.java': 'Persisted outbox entry shape.',
    JAVA + 'delivery/OutboxStore.java': 'Atomic Filepath persistence for the outbox, same rules as SessionStore.',
    JAVA + 'delivery/SyncHealth.java': 'Connection state model for the side panel.',
    JAVA + 'delivery/SyncProblemNotifier.java': 'One-shot chat warnings for broken links and long outages.',
    JAVA + 'ui/components/ConnectionStatusBar.java': 'Side panel connection strip and website links.',
    JAVA + 'util/NotificationCategory.java': 'Per-category notification toggles.',
    JAVA + 'api/CompanionApi.java': 'Member activity, weekly standings, linked characters and sharing (same relay, same auth).',
    JAVA + 'ui/ActivityPanel.java': 'Activity tab: week, weekly top 10, recent activity with verification labels, characters.',
}

# Upstream files changed by 2.0 (on top of any earlier adaptation they had).
SEAM_REASONS = {
    JAVA + 'RevalClanPlugin.java': 'Outbox lifecycle, tick drain, sync warnings, status strip, Activity tab and profile-link wiring.',
    JAVA + 'RevalClanConfig.java': 'Notification category section, weekly digest toggle.',
    JAVA + 'notifiers/BaseNotifier.java': 'Route fire-and-forget achievement/drop events through the outbox.',
    JAVA + 'util/WebhookService.java': 'Outbox transport (single and batch) and connection-health reporting.',
    JAVA + 'util/AnnouncementService.java': 'Category filter and burst cap; muted notifications still acknowledged.',
    JAVA + 'ui/RevalPanel.java': 'Host the connection status strip and the Activity tab.',
    JAVA + 'session/SessionTracker.java': 'Stop cross-replaying summaries the relay refused (403); retry on own login.',
    JAVA + 'session/SessionStore.java': 'foreignReplayRejected flag on persisted sessions.',
}

PINS_FILE = pathlib.Path(__file__).with_name('nightlegion_2_0_pins.json')


def digest(content: bytes) -> str:
    return hashlib.sha256(content.replace(b'\r\n', b'\n')).hexdigest()


def load_pins() -> dict[str, str]:
    return json.loads(PINS_FILE.read_text()) if PINS_FILE.exists() else {}


PINS = load_pins()
OWNED = {path: PINS.get(path, '') for path in OWNED_REASONS}
SEAMS = {path: PINS.get(path, '') for path in SEAM_REASONS}


def verify(root: pathlib.Path) -> list[str]:
    """Paths whose content does not match its pin (or that are missing)."""
    bad = []
    for path, expected in {**OWNED, **SEAMS}.items():
        file = root / path
        if not file.is_file() or not expected or digest(file.read_bytes()) != expected:
            bad.append(path)
    return bad


def pin(root: pathlib.Path = ROOT) -> dict[str, str]:
    pins = {path: digest((root / path).read_bytes()) for path in sorted({**OWNED_REASONS, **SEAM_REASONS})}
    PINS_FILE.write_text(json.dumps(pins, indent=2) + '\n')
    return pins


if __name__ == '__main__':
    if '--pin' in sys.argv:
        print(json.dumps(pin(), indent=2))
    else:
        failures = verify(ROOT)
        print(json.dumps({'nightlegion2Unpinned': failures}, indent=2))
        sys.exit(1 if failures else 0)
