import Combine
import Contacts
import Foundation

/*
 * Contacts saved on this Mac, for the Calls window. Read-only and kept in memory: the list never goes
 * to the phone and names and numbers are never logged. Only the number someone chooses is sent, as
 * `dialer.call` or `calls.request`, exactly like a typed number. Access is asked for only while
 * Settings > Calls > Calls window > Include contacts from this Mac is on.
 */

/// One number of a contact saved on this Mac.
struct MacContactNumber: Equatable, Hashable, Sendable {
    let address: String
    var label: String?
}

/// A contact saved on this Mac: a display name and the numbers that can be dialled.
struct MacContact: Equatable, Hashable, Identifiable, Sendable {
    let id: String
    let name: String
    let numbers: [MacContactNumber]
}

/// Whether the Calls window may read Contacts.app.
enum MacContactsAccess: Equatable, Sendable {
    case notDetermined, denied, restricted, authorized, unavailable
}

/// One callable number for Siri and Shortcuts: a contact's number, or a typed number.
struct MacCallRecipient: Equatable, Hashable, Sendable {
    let name: String
    let number: String
}

/// Reads Contacts.app once, then searches in memory. `@MainActor` so the window can observe it; the
/// fetch itself runs off the main thread and only value types come back.
@MainActor
final class MacContactsStore: ObservableObject {
    @Published private(set) var access: MacContactsAccess
    @Published private(set) var contacts: [MacContact] = []

    private let store = CNContactStore()
    private var loading = false

    init() {
        access = Self.currentAccess()
    }

    /// Ask for access (once) when the setting is on, and load the contacts when it is granted.
    func prepare(enabled: Bool) async {
        guard enabled else { return }
        await requestAccessIfNeeded()
    }

    func requestAccessIfNeeded() async {
        access = Self.currentAccess()
        switch access {
        case .authorized:
            if contacts.isEmpty { reload() }
        case .notDetermined:
            let granted = await withCheckedContinuation { (continuation: CheckedContinuation<Bool, Never>) in
                store.requestAccess(for: .contacts) { granted, _ in
                    continuation.resume(returning: granted)
                }
            }
            access = granted ? .authorized : .denied
            if granted { reload() }
        case .denied, .restricted, .unavailable:
            break
        }
    }

    func reload() {
        guard access == .authorized, !loading else { return }
        loading = true
        Task {
            let found = await Task.detached(priority: .userInitiated) { Self.readContacts() }.value
            contacts = found
            loading = false
        }
    }

    /// The contacts matching what was typed: a name word that starts with it, or part of a number.
    func matching(_ query: String, limit: Int = 50) -> [MacContact] {
        guard access == .authorized else { return [] }
        return Self.matching(contacts, query: query, limit: limit)
    }

    /// Whether this Mac has already allowed Continoid to read Contacts.app.
    nonisolated static var isAuthorized: Bool {
        CNContactStore.authorizationStatus(for: .contacts) == .authorized
    }

    // MARK: - Pure parts (tested without Contacts.app)

    nonisolated static func matching(_ contacts: [MacContact], query: String, limit: Int = 50) -> [MacContact] {
        let trimmed = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return Array(contacts.prefix(limit)) }
        return Array(contacts.lazy.filter { macContactMatches($0, query: trimmed) }.prefix(limit))
    }

    /// Every callable number of the matching contacts, one entry per number, without repeats.
    nonisolated static func recipients(_ contacts: [MacContact], query: String, limit: Int = 50) -> [MacCallRecipient] {
        var seen = Set<String>()
        return matching(contacts, query: query, limit: limit).flatMap { contact in
            contact.numbers.compactMap { number in
                guard seen.insert(dialerDigits(number.address)).inserted else { return nil }
                return MacCallRecipient(name: contact.name, number: number.address)
            }
        }
    }

    /// Read Contacts.app. A contact with no dialable number, or no name, is skipped; a number that
    /// `normalizedPhoneNumber` refuses (letters, an extension, too few digits) is not callable here.
    nonisolated static func readContacts() -> [MacContact] {
        let store = CNContactStore()
        let keys: [CNKeyDescriptor] = [
            CNContactNamePrefixKey as CNKeyDescriptor,
            CNContactGivenNameKey as CNKeyDescriptor,
            CNContactMiddleNameKey as CNKeyDescriptor,
            CNContactFamilyNameKey as CNKeyDescriptor,
            CNContactNameSuffixKey as CNKeyDescriptor,
            CNContactNicknameKey as CNKeyDescriptor,
            CNContactOrganizationNameKey as CNKeyDescriptor,
            CNContactPhoneNumbersKey as CNKeyDescriptor,
            CNContactFormatter.descriptorForRequiredKeys(for: .fullName),
        ]
        let request = CNContactFetchRequest(keysToFetch: keys)
        request.sortOrder = .givenName

        var found: [MacContact] = []
        do {
            try store.enumerateContacts(with: request) { contact, _ in
                var seen = Set<String>()
                let numbers = contact.phoneNumbers.compactMap { value -> MacContactNumber? in
                    let address = value.value.stringValue.trimmingCharacters(in: .whitespacesAndNewlines)
                    guard normalizedPhoneNumber(address) != nil else { return nil }
                    guard seen.insert(dialerDigits(address)).inserted else { return nil }
                    let label = CNLabeledValue<CNPhoneNumber>.localizedString(forLabel: value.label ?? "")
                        .trimmingCharacters(in: .whitespacesAndNewlines)
                    return MacContactNumber(address: address, label: label.isEmpty ? nil : label)
                }
                guard !numbers.isEmpty else { return }

                let formatted = CNContactFormatter.string(from: contact, style: .fullName)?
                    .trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
                let organization = contact.organizationName.trimmingCharacters(in: .whitespacesAndNewlines)
                let name = formatted.isEmpty ? organization : formatted
                guard !name.isEmpty else { return }
                found.append(MacContact(id: contact.identifier, name: name, numbers: numbers))
            }
        } catch {
            return []
        }
        return found
    }

    private static func currentAccess() -> MacContactsAccess {
        switch CNContactStore.authorizationStatus(for: .contacts) {
        case .authorized: .authorized
        case .denied: .denied
        case .restricted: .restricted
        case .notDetermined: .notDetermined
        @unknown default: .unavailable
        }
    }
}

/// A name word that starts with the query, or a number that contains its digits.
func macContactMatches(_ contact: MacContact, query: String) -> Bool {
    let trimmed = query.trimmingCharacters(in: .whitespacesAndNewlines)
    guard !trimmed.isEmpty else { return true }
    let digits = dialerDigits(trimmed)
    let looksNumeric = digits.count >= 2
        && digits.count == trimmed.filter({ !$0.isWhitespace && !"+-().".contains($0) }).count
    if looksNumeric, contact.numbers.contains(where: { dialerDigits($0.address).contains(digits) }) { return true }
    return callsNameMatches(contact.name, query: trimmed)
}
