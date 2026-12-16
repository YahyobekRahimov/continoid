#!/usr/bin/env python3
"""Writes protocol/test-vectors/phone-quiet-v1.json: phone quiet controls (phone_quiet_draft1, docs/protocol.md).

status: phone.quiet_status payloads as the Mac decodes them.
set: phone.quiet_set payloads as the phone decodes them.
result: phone.quiet_result payloads as the Mac decodes them.
Expected values are normalised: requestId lowercased, absent optionals null, absent mode on silence+on defaults to silent.
Edit here, then run: python3 protocol/tools/phone_quiet_vectors.py
"""
import json
import pathlib

OUT = pathlib.Path(__file__).resolve().parents[1] / "test-vectors" / "phone-quiet-v1.json"
R = "9c3d4e5f-1a2b-4c8d-9e0f-123456789abc"
MAX_MS = 86_400_000


def sized(prefix, total, suffix='"}'):
    """A JSON object string of exactly `total` bytes: prefix, padding, then suffix."""
    body = prefix + "x" * (total - len(prefix.encode()) - len(suffix)) + suffix
    assert len(body.encode()) == total
    return body


status, set_req, result = [], [], []


def add(target, name, p, expect, raw=False):
    target.append({"name": name, ("plaintextString" if raw else "plaintext"): p, "expect": expect})


# phone.quiet_status
st_expect = lambda **kw: {
    "dndAccess": True, "dndActive": False, "dndOwned": False, "dndRemainingMs": None,
    "ringerMode": "normal", "silenceOwned": False, "silenceRemainingMs": None, **kw,
}
st_raw = lambda **kw: {
    "version": 1, "dndAccess": True, "dndActive": False, "dndOwned": False,
    "ringerMode": "normal", "silenceOwned": False, **kw,
}

add(status, "all normal with DND access", st_raw(), st_expect())
add(status, "no DND access", st_raw(dndAccess=False), st_expect(dndAccess=False))
add(status, "owned DND timed",
    st_raw(dndActive=True, dndOwned=True, dndRemainingMs=1_800_000),
    st_expect(dndActive=True, dndOwned=True, dndRemainingMs=1_800_000))
add(status, "owned silent ringer timed",
    st_raw(ringerMode="silent", silenceOwned=True, silenceRemainingMs=900_000),
    st_expect(ringerMode="silent", silenceOwned=True, silenceRemainingMs=900_000))
add(status, "owned vibrate untimed",
    st_raw(ringerMode="vibrate", silenceOwned=True),
    st_expect(ringerMode="vibrate", silenceOwned=True))
add(status, "remaining boundaries 0 and 86,400,000",
    st_raw(dndActive=True, dndOwned=True, dndRemainingMs=0, ringerMode="silent", silenceOwned=True, silenceRemainingMs=MAX_MS),
    st_expect(dndActive=True, dndOwned=True, dndRemainingMs=0, ringerMode="silent", silenceOwned=True, silenceRemainingMs=MAX_MS))
add(status, "remaining ignored when not owned",
    st_raw(dndActive=True, dndOwned=False, dndRemainingMs=60_000, ringerMode="silent", silenceOwned=False, silenceRemainingMs=60_000),
    st_expect(dndActive=True, ringerMode="silent"))
add(status, "null remaining counts as absent and unknown fields ignored",
    st_raw(dndRemainingMs=None, silenceRemainingMs=None, extra="x"), st_expect())
add(status, "version written as 1.0",
    '{"version":1.0,"dndAccess":true,"dndActive":false,"dndOwned":false,"ringerMode":"normal","silenceOwned":false}',
    st_expect(), raw=True)
add(status, "exactly 1,024 bytes",
    sized('{"version":1,"dndAccess":true,"dndActive":false,"dndOwned":false,"ringerMode":"normal","silenceOwned":false,"pad":"', 1024),
    st_expect(), raw=True)
add(status, "unknown ringerMode", st_raw(ringerMode="loud"), "reject")
add(status, "ringerMode as number", st_raw(ringerMode=0), "reject")
add(status, "dndAccess missing",
    {"version": 1, "dndActive": False, "dndOwned": False, "ringerMode": "normal", "silenceOwned": False}, "reject")
add(status, "dndActive as number", st_raw(dndActive=1), "reject")
add(status, "dndOwned as string", st_raw(dndOwned="false"), "reject")
add(status, "silenceOwned missing",
    {"version": 1, "dndAccess": True, "dndActive": False, "dndOwned": False, "ringerMode": "normal"}, "reject")
add(status, "dndRemainingMs negative", st_raw(dndActive=True, dndOwned=True, dndRemainingMs=-1), "reject")
add(status, "dndRemainingMs over 24 hours", st_raw(dndActive=True, dndOwned=True, dndRemainingMs=MAX_MS + 1), "reject")
add(status, "silenceRemainingMs decimal", '{"version":1,"dndAccess":true,"dndActive":false,"dndOwned":false,"ringerMode":"silent","silenceOwned":true,"silenceRemainingMs":10.5}', "reject", raw=True)
add(status, "silenceRemainingMs boolean", st_raw(ringerMode="silent", silenceOwned=True, silenceRemainingMs=True), "reject")
add(status, "version 2", {**st_raw(), "version": 2}, "reject")
add(status, "over 1,024 bytes",
    sized('{"version":1,"dndAccess":true,"dndActive":false,"dndOwned":false,"ringerMode":"normal","silenceOwned":false,"pad":"', 1025),
    "reject", raw=True)
add(status, "duplicate JSON key",
    '{"version":1,"dndAccess":true,"dndAccess":false,"dndActive":false,"dndOwned":false,"ringerMode":"normal","silenceOwned":false}',
    "reject", raw=True)

# phone.quiet_set
qs_expect = lambda **kw: {"requestId": R, "target": "dnd", "action": "on", "mode": None, "durationSeconds": None, **kw}
add(set_req, "dnd on indefinite",
    {"version": 1, "requestId": R, "target": "dnd", "action": "on"}, qs_expect())
add(set_req, "dnd on with null optionals",
    {"version": 1, "requestId": R, "target": "dnd", "action": "on", "mode": None, "durationSeconds": None}, qs_expect())
add(set_req, "dnd on timed 30m",
    {"version": 1, "requestId": R, "target": "dnd", "action": "on", "durationSeconds": 1800},
    qs_expect(durationSeconds=1800))
add(set_req, "dnd on min and max duration (1 and 86400)",
    {"version": 1, "requestId": R, "target": "dnd", "action": "on", "durationSeconds": 86400},
    qs_expect(durationSeconds=86400))
add(set_req, "dnd off",
    {"version": 1, "requestId": R, "target": "dnd", "action": "off"},
    qs_expect(action="off"))
add(set_req, "silence on default mode (silent)",
    {"version": 1, "requestId": R, "target": "silence", "action": "on"},
    qs_expect(target="silence", mode="silent"))
add(set_req, "silence on explicit silent timed 1s",
    {"version": 1, "requestId": R, "target": "silence", "action": "on", "mode": "silent", "durationSeconds": 1},
    qs_expect(target="silence", mode="silent", durationSeconds=1))
add(set_req, "silence on vibrate timed 1h",
    {"version": 1, "requestId": R, "target": "silence", "action": "on", "mode": "vibrate", "durationSeconds": 3600},
    qs_expect(target="silence", mode="vibrate", durationSeconds=3600))
add(set_req, "silence off",
    {"version": 1, "requestId": R, "target": "silence", "action": "off"},
    qs_expect(target="silence", action="off"))
add(set_req, "uppercase requestId, duration as 60.0 and extra field ignored",
    '{"version":1,"requestId":"%s","target":"dnd","action":"on","durationSeconds":60.0,"extra":1}' % R.upper(),
    qs_expect(durationSeconds=60), raw=True)
add(set_req, "exactly 512 bytes",
    sized('{"version":1,"requestId":"%s","target":"dnd","action":"on","pad":"' % R, 512),
    qs_expect(), raw=True)
add(set_req, "unknown target", {"version": 1, "requestId": R, "target": "ring", "action": "on"}, "reject")
add(set_req, "unknown action", {"version": 1, "requestId": R, "target": "dnd", "action": "toggle"}, "reject")
add(set_req, "mode set on dnd",
    {"version": 1, "requestId": R, "target": "dnd", "action": "on", "mode": "silent"}, "reject")
add(set_req, "mode set on silence off",
    {"version": 1, "requestId": R, "target": "silence", "action": "off", "mode": "vibrate"}, "reject")
add(set_req, "unknown mode",
    {"version": 1, "requestId": R, "target": "silence", "action": "on", "mode": "quiet"}, "reject")
add(set_req, "mode as number",
    {"version": 1, "requestId": R, "target": "silence", "action": "on", "mode": 1}, "reject")
add(set_req, "durationSeconds 0",
    {"version": 1, "requestId": R, "target": "dnd", "action": "on", "durationSeconds": 0}, "reject")
add(set_req, "durationSeconds negative",
    {"version": 1, "requestId": R, "target": "dnd", "action": "on", "durationSeconds": -5}, "reject")
add(set_req, "durationSeconds over 86,400",
    {"version": 1, "requestId": R, "target": "dnd", "action": "on", "durationSeconds": 86401}, "reject")
add(set_req, "durationSeconds decimal",
    '{"version":1,"requestId":"%s","target":"dnd","action":"on","durationSeconds":30.5}' % R, "reject", raw=True)
add(set_req, "durationSeconds boolean",
    {"version": 1, "requestId": R, "target": "dnd", "action": "on", "durationSeconds": True}, "reject")
add(set_req, "durationSeconds on off action",
    {"version": 1, "requestId": R, "target": "dnd", "action": "off", "durationSeconds": 60}, "reject")
add(set_req, "requestId not a UUID",
    {"version": 1, "requestId": "dnd-1", "target": "dnd", "action": "on"}, "reject")
add(set_req, "version 2",
    {"version": 2, "requestId": R, "target": "dnd", "action": "on"}, "reject")
add(set_req, "over 512 bytes",
    sized('{"version":1,"requestId":"%s","target":"dnd","action":"on","pad":"' % R, 513),
    "reject", raw=True)
add(set_req, "duplicate JSON key",
    '{"version":1,"requestId":"%s","target":"dnd","target":"silence","action":"on"}' % R,
    "reject", raw=True)

# phone.quiet_result
qr_expect = lambda target, status_, reason=None: {"requestId": R, "target": target, "status": status_, "reason": reason}
add(result, "dnd done", {"version": 1, "requestId": R, "target": "dnd", "status": "done"}, qr_expect("dnd", "done"))
add(result, "silence done", {"version": 1, "requestId": R, "target": "silence", "status": "done"}, qr_expect("silence", "done"))
for reason in ["disabled", "permission_required", "invalid", "rate_limited", "unavailable", "failed"]:
    add(result, f"refused {reason}",
        {"version": 1, "requestId": R, "target": "dnd", "status": "refused", "reason": reason},
        qr_expect("dnd", "refused", reason))
add(result, "unknown reason on refused reads as failed",
    {"version": 1, "requestId": R, "target": "silence", "status": "refused", "reason": "busy"},
    qr_expect("silence", "refused", "failed"))
add(result, "missing reason on refused reads as failed",
    {"version": 1, "requestId": R, "target": "dnd", "status": "refused"},
    qr_expect("dnd", "refused", "failed"))
add(result, "reason on done is ignored",
    {"version": 1, "requestId": R, "target": "dnd", "status": "done", "reason": "failed"},
    qr_expect("dnd", "done"))
add(result, "uppercase requestId is read lowercased",
    {"version": 1, "requestId": R.upper(), "target": "silence", "status": "done"},
    qr_expect("silence", "done"))
add(result, "exactly 512 bytes",
    sized('{"version":1,"requestId":"%s","target":"dnd","status":"done","pad":"' % R, 512),
    qr_expect("dnd", "done"), raw=True)
add(result, "unknown target", {"version": 1, "requestId": R, "target": "focus", "status": "done"}, "reject")
add(result, "unknown status", {"version": 1, "requestId": R, "target": "dnd", "status": "ok"}, "reject")
add(result, "requestId not a UUID", {"version": 1, "requestId": "x", "target": "dnd", "status": "done"}, "reject")
add(result, "version 2", {"version": 2, "requestId": R, "target": "dnd", "status": "done"}, "reject")
add(result, "over 512 bytes",
    sized('{"version":1,"requestId":"%s","target":"dnd","status":"done","pad":"' % R, 513),
    "reject", raw=True)
add(result, "duplicate JSON key",
    '{"version":1,"requestId":"%s","target":"dnd","status":"done","status":"refused"}' % R,
    "reject", raw=True)

out = {
    "format": "continoid.phone-quiet.v1",
    "description": __doc__.strip().split("\n\n")[1],
    "status": status,
    "set": set_req,
    "result": result,
}
if __name__ == "__main__":
    OUT.write_text(json.dumps(out, indent=1, ensure_ascii=False) + "\n", encoding="utf-8")
    print(len(status), len(set_req), len(result))
