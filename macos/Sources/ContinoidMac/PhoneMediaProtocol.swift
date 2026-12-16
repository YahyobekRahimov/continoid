import Foundation

/*
 * What is playing on the phone, in the Mac's panel (`phone_media_draft1`, docs/protocol.md).
 * Shared strict vectors: `protocol/test-vectors/phone-media-v1.json`.
 *
 * The phone reads its current media session through the notification listener it already has;
 * the Mac only receives title, artist, album, player, position and the actions the session takes.
 * No audio, package name or listening history crosses.
 */

let phoneMediaFeatureKey = "phone_media_draft1"

let phoneMediaDetailsKey = "phone_media_details_draft1"

enum PhoneMediaKinds {
    static let state = "media.remote_state"
    static let command = "media.remote_command"
    static let seek = "media.remote_seek"
}

enum PhoneMediaLimits {
    static let stateBytes = 8_192
    static let commandBytes = 512
    static let maximumPositionMs = 604_800_000
    static let playerLength = 64
    static let titleLength = 256
}

enum PhoneMediaCommand: String, Equatable, CaseIterable {
    case play
    case pause
    case toggle
    case next
    case previous
}

/// One `media.remote_state` payload.
struct PhoneNowPlaying: Equatable {
    var active: Bool
    var player: String
    var title: String
    var artist: String
    var album: String
    var playing: Bool
    var positionMs: Int
    var durationMs: Int
    var canPlay: Bool
    var canPause: Bool
    var canNext: Bool
    var canPrevious: Bool
    var canSeek = false
    var artwork: Data?

    static let inactive = PhoneNowPlaying(
        active: false, player: "", title: "", artist: "", album: "", playing: false,
        positionMs: 0, durationMs: 0, canPlay: false, canPause: false, canNext: false, canPrevious: false
    )

    /// A strict decode, as both clients read it.
    static func decode(_ plaintext: Data, details: Bool = false) -> PhoneNowPlaying? {
        guard plaintext.count <= PhoneMediaLimits.stateBytes,
              isStrictJSONObject(plaintext),
              hasNoDuplicateJSONKeys(plaintext),
              let object = (try? JSONSerialization.jsonObject(with: plaintext)) as? [String: Any],
              jsonInteger(object["version"]) == 1,
              let active = jsonBool(object["active"]) else { return nil }
        if !active {
            guard Set(object.keys).isSubset(of: ["version", "active"]) else { return nil }
            return .inactive
        }
        let extra: Set<String> = details ? ["canSeek", "artwork"] : []
        guard Set(object.keys).subtracting(extra) == [
            "version", "active", "player", "title", "artist", "album", "playing", "position", "duration",
            "canPlay", "canPause", "canNext", "canPrevious",
        ] else { return nil }
        guard let player = object["player"] as? String,
              let title = object["title"] as? String,
              let artist = object["artist"] as? String,
              let album = object["album"] as? String,
              player.utf8.count <= PhoneMediaLimits.playerLength,
              title.utf8.count <= PhoneMediaLimits.titleLength,
              artist.utf8.count <= PhoneMediaLimits.titleLength,
              album.utf8.count <= PhoneMediaLimits.titleLength,
              !title.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty,
              let playing = jsonBool(object["playing"]),
              let position = jsonInteger(object["position"]), (0...PhoneMediaLimits.maximumPositionMs).contains(position),
              let duration = jsonInteger(object["duration"]), (0...PhoneMediaLimits.maximumPositionMs).contains(duration),
              let canPlay = jsonBool(object["canPlay"]),
              let canPause = jsonBool(object["canPause"]),
              let canNext = jsonBool(object["canNext"]),
              let canPrevious = jsonBool(object["canPrevious"]) else { return nil }
        return PhoneNowPlaying(
            active: true, player: player, title: title, artist: artist, album: album, playing: playing,
            positionMs: position, durationMs: duration, canPlay: canPlay, canPause: canPause,
            canNext: canNext, canPrevious: canPrevious, canSeek: details && jsonBool(object["canSeek"]) == true,
            artwork: boundedPhoneJPEG(object["artwork"], maximumBase64: 5_500, edge: 96)
        )
    }

    /// What the phone sends. It uses the same keys the decoder reads.
    func encoded() -> Data? {
        let object: [String: Any] = [
            "version": 1,
            "active": active,
            "player": player,
            "title": title,
            "artist": artist,
            "album": album,
            "playing": playing,
            "position": positionMs,
            "duration": durationMs,
            "canPlay": canPlay,
            "canPause": canPause,
            "canNext": canNext,
            "canPrevious": canPrevious,
        ]
        return try? JSONSerialization.data(withJSONObject: object, options: [.sortedKeys])
    }
}

/// One `media.remote_command` payload.
struct PhoneMediaCommandPacket: Equatable {
    let command: PhoneMediaCommand

    static func decode(_ plaintext: Data) -> PhoneMediaCommandPacket? {
        guard plaintext.count <= PhoneMediaLimits.commandBytes,
              isStrictJSONObject(plaintext),
              hasNoDuplicateJSONKeys(plaintext),
              let object = (try? JSONSerialization.jsonObject(with: plaintext)) as? [String: Any],
              Set(object.keys) == ["version", "command"],
              jsonInteger(object["version"]) == 1,
              let raw = object["command"] as? String,
              let command = PhoneMediaCommand(rawValue: raw) else { return nil }
        return PhoneMediaCommandPacket(command: command)
    }

    func encoded() -> Data? {
        try? JSONSerialization.data(withJSONObject: ["version": 1, "command": command.rawValue], options: [.sortedKeys])
    }
}

#if os(macOS)
/// A short human line for the panel ("3:42 of 4:05" or "Paused").
func phoneMediaPositionText(_ state: PhoneNowPlaying) -> String {
    guard state.durationMs > 0 else { return "" }
    return String(format: L10n.text("phoneMedia.position", fallback: "%1$@ of %2$@"),
                  phoneMediaTime(state.positionMs), phoneMediaTime(state.durationMs))
}

func phoneMediaTime(_ milliseconds: Int) -> String {
    let total = max(0, milliseconds / 1000)
    let hours = total / 3600
    let minutes = (total % 3600) / 60
    let seconds = total % 60
    return hours > 0
        ? String(format: "%d:%02d:%02d", hours, minutes, seconds)
        : String(format: "%d:%02d", minutes, seconds)
}
#endif
