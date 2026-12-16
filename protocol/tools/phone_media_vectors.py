#!/usr/bin/env python3
"""Writes protocol/test-vectors/phone-media-v1.json: what plays on the phone (phone_media_draft1, docs/protocol.md).

state: media.remote_state payloads as both clients decode them.
command: media.remote_command payloads as the phone decodes them.
Expected values are normalised: absent optionals null, inactive states carry only active false.
Edit here, then run: python3 protocol/tools/phone_media_vectors.py
"""
import json
import pathlib

OUT = pathlib.Path(__file__).resolve().parents[1] / "test-vectors" / "phone-media-v1.json"

state, command = [], []


def normalised(payload):
    return {key: value for key, value in payload.items() if key != "version"}


def add_state(name, payload, expect):
    state.append({"name": name, "plaintext": payload, "expect": normalised(expect)})


def add_raw_state(name, payload):
    state.append({"name": name, "plaintextString": payload, "expect": "reject"})


def add_command(name, payload, expect):
    command.append({"name": name, "plaintext": payload, "expect": expect})


playing = {
    "version": 1,
    "active": True,
    "player": "YouTube Music",
    "title": "Night Drive",
    "artist": "The Wires",
    "album": "Signals",
    "playing": True,
    "position": 219000,
    "duration": 254000,
    "canPlay": True,
    "canPause": True,
    "canNext": True,
    "canPrevious": True,
}

add_state("a playing track with every action", playing, playing)

paused = dict(playing, playing=False, position=0)
add_state("a paused track", paused, paused)

unknown_artist = dict(
    playing,
    player="Radio",
    title="Live",
    artist="",
    album="",
    duration=0,
    canNext=False,
    canPrevious=False,
)
add_state("a live stream with no artist or length", unknown_artist, unknown_artist)

add_state("nothing is playing", {"version": 1, "active": False}, {"active": False})

add_raw_state("unknown version", '{"version":2,"active":false}')
add_raw_state("missing active", '{"version":1}')
add_raw_state("blank title", json.dumps(dict(playing, title="   "), separators=(",", ":")))
add_raw_state("position past the cap", json.dumps(dict(playing, position=604800001), separators=(",", ":")))
add_raw_state("duplicate key", '{"version":1,"version":1,"active":false}')

for name, action in (
    ("play", "play"),
    ("pause", "pause"),
    ("toggle", "toggle"),
    ("next", "next"),
    ("previous", "previous"),
):
    add_command(name, {"version": 1, "command": action}, {"command": action})

command.append({"name": "unknown command", "plaintext": {"version": 1, "command": "seek"}, "expect": "reject"})
command.append({"name": "unknown version", "plaintext": {"version": 2, "command": "play"}, "expect": "reject"})

OUT.write_text(
    json.dumps(
        {
            "format": "continoid.phone-media.v1",
            "description": (
                "state: media.remote_state payloads as both clients decode them.\n"
                "command: media.remote_command payloads as the phone decodes them.\n"
                "Expected values are normalised: absent optionals null, inactive states carry only active false.\n"
                "Edit here, then run: python3 protocol/tools/phone_media_vectors.py"
            ),
            "state": state,
            "command": command,
        },
        indent=1,
        ensure_ascii=False,
    )
    + "\n",
    encoding="utf-8",
)
