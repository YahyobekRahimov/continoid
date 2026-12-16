#!/usr/bin/env python3
"""Writes protocol/test-vectors/call-controls-v1.json: call controls (call_controls_draft1, docs/protocol.md).

controls: calls.controls payloads as the Mac decodes them.
control: calls.control payloads as the phone decodes them.
controlResult: calls.control_result payloads as the Mac decodes them.
Expected values are normalised: requestId lowercased, absent optionals null (enabled defaults to true).
Edit here, then run: python3 protocol/tools/call_controls_vectors.py
"""
import json
import pathlib

OUT = pathlib.Path(__file__).resolve().parents[1] / "test-vectors" / "call-controls-v1.json"
R = "4a8b2c1d-7e9f-4012-8345-6789abcdef01"
NID = "call-notif-001"
CID = "mute"


def sized(prefix, total, suffix='"}'):
    """A JSON object string of exactly `total` bytes: prefix, padding, then suffix."""
    body = prefix + "x" * (total - len(prefix.encode()) - len(suffix)) + suffix
    assert len(body.encode()) == total
    return body


controls, control, control_result = [], [], []


def add(target, name, p, expect, raw=False):
    target.append({"name": name, ("plaintextString" if raw else "plaintext"): p, "expect": expect})


def item(id_, role, title, active=None, enabled=True):
    return {"id": id_, "role": role, "title": title, "active": active, "enabled": enabled}


def ctrl_expect(notification_id, call_type, items):
    return {"notificationId": notification_id, "callType": call_type, "controls": items}


# calls.controls
mute_off = {"id": "sys:mute", "role": "mute", "title": "Mute", "active": False, "enabled": True}
speaker_on = {"id": "sys:speaker", "role": "speaker", "title": "Speaker", "active": True}
hold_off = {"id": "notif:hold", "role": "hold", "title": "Hold", "active": False, "enabled": True}
hang_up = {"id": "sys:hang_up", "role": "hang_up", "title": "Hang Up"}

add(controls, "ongoing call with mute, speaker, hold and hang up",
    {"version": 1, "notificationId": NID, "callType": "ongoing", "controls": [mute_off, speaker_on, hold_off, hang_up]},
    ctrl_expect(NID, "ongoing", [
        item("sys:mute", "mute", "Mute", active=False, enabled=True),
        item("sys:speaker", "speaker", "Speaker", active=True, enabled=True),
        item("notif:hold", "hold", "Hold", active=False, enabled=True),
        item("sys:hang_up", "hang_up", "Hang Up", active=None, enabled=True),
    ]))
add(controls, "incoming call with answer, decline and disabled mute",
    {"version": 1, "notificationId": NID, "callType": "incoming", "controls": [
        {"id": "sys:answer", "role": "answer", "title": "Answer"},
        {"id": "sys:decline", "role": "decline", "title": "Decline"},
        {"id": "sys:mute", "role": "mute", "title": "Mute", "active": False, "enabled": False},
    ]},
    ctrl_expect(NID, "incoming", [
        item("sys:answer", "answer", "Answer"),
        item("sys:decline", "decline", "Decline"),
        item("sys:mute", "mute", "Mute", active=False, enabled=False),
    ]))
add(controls, "screening and unknown call types",
    {"version": 1, "notificationId": NID, "callType": "screening", "controls": []},
    ctrl_expect(NID, "screening", []))
add(controls, "unknown callType",
    {"version": 1, "notificationId": NID, "callType": "unknown", "controls": []},
    ctrl_expect(NID, "unknown", []))
add(controls, "6 controls (maximum)",
    {"version": 1, "notificationId": NID, "callType": "ongoing",
     "controls": [{"id": f"c{i}", "role": r, "title": f"C{i}"}
                  for i, r in enumerate(["mute", "speaker", "hold", "answer", "decline", "hang_up"])]},
    ctrl_expect(NID, "ongoing", [
        item(f"c{i}", r, f"C{i}") for i, r in enumerate(["mute", "speaker", "hold", "answer", "decline", "hang_up"])
    ]))
add(controls, "unknown string role reads as other",
    {"version": 1, "notificationId": NID, "callType": "ongoing",
     "controls": [{"id": "bt", "role": "bluetooth", "title": "Bluetooth", "active": None, "enabled": None}]},
    ctrl_expect(NID, "ongoing", [item("bt", "other", "Bluetooth", active=None, enabled=True)]))
add(controls, "invalid and duplicate entries are dropped while valid entries stay",
    {"version": 1, "notificationId": NID, "callType": "ongoing", "controls": [
        {"id": "", "role": "mute", "title": "Empty ID"},
        {"id": "i" * 65, "role": "mute", "title": "Long ID"},
        {"id": "a\u0007b", "role": "mute", "title": "Ctrl ID"},
        {"id": "bad_role", "role": 3, "title": "Bad role"},
        {"id": "bad_title", "role": "mute", "title": "   "},
        {"id": "long_title", "role": "mute", "title": "t" * 65},
        {"id": "ctrl_title", "role": "mute", "title": "a\nb"},
        {"id": "bad_active", "role": "mute", "title": "Mute", "active": 1},
        {"id": "bad_enabled", "role": "mute", "title": "Mute", "enabled": "yes"},
        {"id": "dup", "role": "mute", "title": "First", "active": True},
        {"id": "dup", "role": "speaker", "title": "Second", "active": False},
    ]},
    ctrl_expect(NID, "ongoing", [item("dup", "mute", "First", active=True, enabled=True)]))
add(controls, "unknown fields and version 1.0",
    '{"version":1.0,"notificationId":"%s","callType":"ongoing","controls":[],"extra":{"a":1}}' % NID,
    ctrl_expect(NID, "ongoing", []), raw=True)
add(controls, "notificationId of 512 characters",
    {"version": 1, "notificationId": "n" * 512, "callType": "ongoing", "controls": []},
    ctrl_expect("n" * 512, "ongoing", []))
add(controls, "exactly 2,048 bytes",
    sized('{"version":1,"notificationId":"%s","callType":"ongoing","controls":[],"pad":"' % NID, 2048),
    ctrl_expect(NID, "ongoing", []), raw=True)
add(controls, "7 controls (over limit)",
    {"version": 1, "notificationId": NID, "callType": "ongoing",
     "controls": [{"id": f"c{i}", "role": "other", "title": f"C{i}"} for i in range(7)]},
    "reject")
add(controls, "controls missing", {"version": 1, "notificationId": NID, "callType": "ongoing"}, "reject")
add(controls, "controls not an array", {"version": 1, "notificationId": NID, "callType": "ongoing", "controls": {}}, "reject")
add(controls, "unknown callType value", {"version": 1, "notificationId": NID, "callType": "ringing", "controls": []}, "reject")
add(controls, "callType as a number", {"version": 1, "notificationId": NID, "callType": 1, "controls": []}, "reject")
add(controls, "empty notificationId", {"version": 1, "notificationId": "", "callType": "ongoing", "controls": []}, "reject")
add(controls, "blank notificationId", {"version": 1, "notificationId": "   ", "callType": "ongoing", "controls": []}, "reject")
add(controls, "notificationId of 513 characters",
    {"version": 1, "notificationId": "n" * 513, "callType": "ongoing", "controls": []}, "reject")
add(controls, "version 2", {"version": 2, "notificationId": NID, "callType": "ongoing", "controls": []}, "reject")
add(controls, "version boolean", {"version": True, "notificationId": NID, "callType": "ongoing", "controls": []}, "reject")
add(controls, "over 2,048 bytes",
    sized('{"version":1,"notificationId":"%s","callType":"ongoing","controls":[],"pad":"' % NID, 2049),
    "reject", raw=True)
add(controls, "duplicate JSON key",
    '{"version":1,"version":1,"notificationId":"%s","callType":"ongoing","controls":[]}' % NID,
    "reject", raw=True)
add(controls, "lenient JSON", "{version:1,notificationId:'%s',callType:'ongoing',controls:[]}" % NID, "reject", raw=True)

# calls.control
req = lambda **kw: {"requestId": R, "notificationId": NID, "controlId": CID, "desiredActive": None, **kw}
add(control, "mute on", {"version": 1, "requestId": R, "notificationId": NID, "controlId": CID, "desiredActive": True},
    req(desiredActive=True))
add(control, "mute off", {"version": 1, "requestId": R, "notificationId": NID, "controlId": CID, "desiredActive": False},
    req(desiredActive=False))
add(control, "trigger without desiredActive", {"version": 1, "requestId": R, "notificationId": NID, "controlId": "hang_up"},
    req(controlId="hang_up"))
add(control, "null desiredActive counts as absent",
    {"version": 1, "requestId": R, "notificationId": NID, "controlId": CID, "desiredActive": None}, req())
add(control, "uppercase requestId is read lowercased",
    {"version": 1, "requestId": R.upper(), "notificationId": NID, "controlId": CID}, req())
add(control, "64-char controlId and unknown field ignored",
    {"version": 1, "requestId": R, "notificationId": NID, "controlId": "a" * 64, "extra": True}, req(controlId="a" * 64))
add(control, "version written as 1.0",
    '{"version":1.0,"requestId":"%s","notificationId":"%s","controlId":"%s"}' % (R, NID, CID), req(), raw=True)
add(control, "exactly 512 bytes",
    sized('{"version":1,"requestId":"%s","notificationId":"%s","controlId":"%s","pad":"' % (R, NID, CID), 512),
    req(), raw=True)
add(control, "requestId not a UUID", {"version": 1, "requestId": "req-1", "notificationId": NID, "controlId": CID}, "reject")
add(control, "requestId missing", {"version": 1, "notificationId": NID, "controlId": CID}, "reject")
add(control, "empty notificationId", {"version": 1, "requestId": R, "notificationId": "", "controlId": CID}, "reject")
add(control, "513-char notificationId", {"version": 1, "requestId": R, "notificationId": "n" * 513, "controlId": CID}, "reject")
add(control, "empty controlId", {"version": 1, "requestId": R, "notificationId": NID, "controlId": ""}, "reject")
add(control, "65-char controlId", {"version": 1, "requestId": R, "notificationId": NID, "controlId": "a" * 65}, "reject")
add(control, "control char in controlId", {"version": 1, "requestId": R, "notificationId": NID, "controlId": "a\nb"}, "reject")
add(control, "desiredActive as string", {"version": 1, "requestId": R, "notificationId": NID, "controlId": CID, "desiredActive": "true"}, "reject")
add(control, "desiredActive as number", {"version": 1, "requestId": R, "notificationId": NID, "controlId": CID, "desiredActive": 1}, "reject")
add(control, "version 2", {"version": 2, "requestId": R, "notificationId": NID, "controlId": CID}, "reject")
add(control, "over 512 bytes",
    sized('{"version":1,"requestId":"%s","notificationId":"%s","controlId":"%s","pad":"' % (R, NID, CID), 513),
    "reject", raw=True)
add(control, "duplicate JSON key",
    '{"version":1,"requestId":"%s","notificationId":"%s","controlId":"%s","controlId":"x"}' % (R, NID, CID),
    "reject", raw=True)

# calls.control_result
res = lambda status, reason=None, active=None, **kw: {
    "requestId": R, "notificationId": NID, "controlId": CID, "status": status, "reason": reason, "active": active, **kw
}
add(control_result, "done with active true",
    {"version": 1, "requestId": R, "notificationId": NID, "controlId": CID, "status": "done", "active": True},
    res("done", active=True))
add(control_result, "done without active",
    {"version": 1, "requestId": R, "notificationId": NID, "controlId": "hang_up", "status": "done"},
    res("done", controlId="hang_up"))
for reason in ["disabled", "not_found", "unavailable", "permission_required", "failed"]:
    add(control_result, f"refused {reason}",
        {"version": 1, "requestId": R, "notificationId": NID, "controlId": CID, "status": "refused", "reason": reason},
        res("refused", reason=reason))
add(control_result, "unknown reason on refused reads as failed",
    {"version": 1, "requestId": R, "notificationId": NID, "controlId": CID, "status": "refused", "reason": "busy"},
    res("refused", reason="failed"))
add(control_result, "missing reason on refused reads as failed",
    {"version": 1, "requestId": R, "notificationId": NID, "controlId": CID, "status": "refused"},
    res("refused", reason="failed"))
add(control_result, "reason on done is ignored",
    {"version": 1, "requestId": R, "notificationId": NID, "controlId": CID, "status": "done", "reason": "failed", "active": False},
    res("done", active=False))
add(control_result, "uppercase requestId is read lowercased",
    {"version": 1, "requestId": R.upper(), "notificationId": NID, "controlId": CID, "status": "done"},
    res("done"))
add(control_result, "exactly 512 bytes",
    sized('{"version":1,"requestId":"%s","notificationId":"%s","controlId":"%s","status":"done","pad":"' % (R, NID, CID), 512),
    res("done"), raw=True)
add(control_result, "unknown status",
    {"version": 1, "requestId": R, "notificationId": NID, "controlId": CID, "status": "ok"}, "reject")
add(control_result, "status missing", {"version": 1, "requestId": R, "notificationId": NID, "controlId": CID}, "reject")
add(control_result, "active as number",
    {"version": 1, "requestId": R, "notificationId": NID, "controlId": CID, "status": "done", "active": 1}, "reject")
add(control_result, "requestId not a UUID",
    {"version": 1, "requestId": "x", "notificationId": NID, "controlId": CID, "status": "done"}, "reject")
add(control_result, "empty notificationId",
    {"version": 1, "requestId": R, "notificationId": "", "controlId": CID, "status": "done"}, "reject")
add(control_result, "empty controlId",
    {"version": 1, "requestId": R, "notificationId": NID, "controlId": "", "status": "done"}, "reject")
add(control_result, "version 2",
    {"version": 2, "requestId": R, "notificationId": NID, "controlId": CID, "status": "done"}, "reject")
add(control_result, "over 512 bytes",
    sized('{"version":1,"requestId":"%s","notificationId":"%s","controlId":"%s","status":"done","pad":"' % (R, NID, CID), 513),
    "reject", raw=True)
add(control_result, "duplicate JSON key",
    '{"version":1,"requestId":"%s","notificationId":"%s","controlId":"%s","status":"done","status":"refused"}' % (R, NID, CID),
    "reject", raw=True)

out = {
    "format": "continoid.call-controls.v1",
    "description": __doc__.strip().split("\n\n")[1],
    "controls": controls,
    "control": control,
    "controlResult": control_result,
}
if __name__ == "__main__":
    OUT.write_text(json.dumps(out, indent=1, ensure_ascii=False) + "\n", encoding="utf-8")
    print(len(controls), len(control), len(control_result))
