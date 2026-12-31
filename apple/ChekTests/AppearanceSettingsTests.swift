import SwiftUI
import Testing
@testable import Chek

/// The app's theme, and how iOS's icon names map to the icons offered.
struct AppearanceSettingsTests {
    private func freshDefaults() -> UserDefaults {
        let name = "ChekTests.\(UUID().uuidString)"
        let defaults = UserDefaults(suiteName: name)!
        defaults.removePersistentDomain(forName: name)
        return defaults
    }

    @Test func themeStartsAsChek() {
        let settings = AppearanceSettings(defaults: freshDefaults(), alternateIconName: nil)
        #expect(settings.theme == .chek)
    }

    @Test func themeSurvivesRelaunch() {
        let defaults = freshDefaults()
        AppearanceSettings(defaults: defaults, alternateIconName: nil).theme = .chibiManga
        #expect(AppearanceSettings(defaults: defaults, alternateIconName: nil).theme == .chibiManga)
    }

    @Test func iconFollowsTheNameIOSReports() {
        #expect(AppearanceSettings(defaults: freshDefaults(), alternateIconName: "ChibiManga").icon == .chibiManga)
        #expect(AppearanceSettings(defaults: freshDefaults(), alternateIconName: nil).icon == .chek)
    }

    @Test func unknownIconNameMeansThePrimaryIcon() {
        #expect(AppIcon(alternateName: "Retired") == .chek)
    }

    @Test func everyIconRoundTripsThroughItsName() {
        for icon in AppIcon.allCases {
            #expect(AppIcon(alternateName: icon.alternateName) == icon)
        }
    }

    /// Text needs 4.5 to 1 against what's behind it, and a filled button's
    /// text is white.
    @Test(arguments: AppTheme.allCases, [UIUserInterfaceStyle.light, .dark])
    func whiteTextReadsOnButtons(_ theme: AppTheme, _ style: UIUserInterfaceStyle) {
        let fill = UIColor(theme.fill).resolvedColor(with: UITraitCollection(userInterfaceStyle: style))
        var red: CGFloat = 0, green: CGFloat = 0, blue: CGFloat = 0
        #expect(fill.getRed(&red, green: &green, blue: &blue, alpha: nil))
        func linear(_ value: CGFloat) -> CGFloat {
            value <= 0.04045 ? value / 12.92 : pow((value + 0.055) / 1.055, 2.4)
        }
        let luminance = 0.2126 * linear(red) + 0.7152 * linear(green) + 0.0722 * linear(blue)
        #expect(1.05 / (luminance + 0.05) >= 4.5)
    }
}
