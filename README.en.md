&nbsp; <img src="https://github.com/oliexdev/openScale/blob/master/fastlane/metadata/android/en-GB/images/icon.png" alt="openScale logo" height="60"/> &nbsp;openScale [![CI](https://github.com/oliexdev/openScale/actions/workflows/ci_master.yml/badge.svg)](https://github.com/oliexdev/openScale/actions/workflows/ci_master.yml)
[![Translation status](https://hosted.weblate.org/widgets/openscale/-/strings/svg-badge.svg)](https://hosted.weblate.org/engage/openscale/?utm_source=widget)
=========

[繁體中文（主要維護版本）](README.md) | English

This project is a fork of [oliexdev/openScale](https://github.com/oliexdev/openScale).
The fork's planned distribution is Android debug APKs only; it is not published to Google Play
or the Apple App Store. Upstream releases and store listings are separate from this fork.

Debug builds use the `com.health.openscale.debug` application ID, so they install separately
from the upstream release and do not automatically share its data. Debugging increases local
data exposure: authorize USB debugging only on trusted computers and turn it off afterwards.
Back up existing measurements before testing. New clinical features remain in development.

# Summary :clipboard:

Monitor and track your weight, BMI, body fat, body water, muscle and other body metrics in an open source app that:
* has an easy to use user interface with graphs,
* supports various Bluetooth scales,
* doesn't require you to create an account,
* can be configured to only show the metrics you care about, and
* respects your privacy and lets you decide what to do with your data.

# Bluetooth device support :rocket:
For this fork, the authoritative source is its [handler registry](android_app/app/src/main/java/com/health/openscale/core/bluetooth/ScaleFactory.kt) and each handler's `models` declarations. The [device recognition test catalog](android_app/app/src/test/java/com/health/openscale/core/bluetooth/ScaleCatalog.kt) contains test cases, not a list of devices verified end to end.

For scales without Bluetooth, or Bluetooth scales not (yet) supported by openScale, measurements can be manually entered in a quick and easy way.

Bluetooth settings can save multiple devices, including unsupported ones without enabling data collection. When startup auto-connect is enabled with multiple devices, supported non-diagnostic devices are tried in saved order until one connects or a broadcast device is found. The app does not continuously scan in the background.

# Supported metrics :chart_with_upwards_trend:
Weight, BMI (body mass index), body water, muscle, LBM (lean body mass), body fat, bone mass, waist circumference, waist-to-height ratio, hip circumference, waist-hip ratio, visceral fat, chest circumference, thigh circumference, biceps circumference, neck circumference, body fat caliper, BMR (basal metabolic rate), TDEE (Total Daily Energy Expenditure), Calories and custom metrics. Each entry can also have an optional comment.

Blood pressure, glucose and uric acid can be entered in separate manual-entry categories.
Glucose supports mg/dL and mmol/L; uric acid supports mg/dL and µmol/L. These readings are not
carried forward to the next measurement.

Bodecoder SE208 handles delayed `0x14` composition results and treats `0x02` as a
non-terminal pending status. Sinocare EA19/EA26 Pro and Yuwell GU100 are not integrated in this
branch. The proven Sinocare `53 4E` framing and diagnostic parser are retained as future extension
points, but these meters are not selectable and no glucose decoding is claimed.

The current target is blood-pressure and blood-glucose synchronization and display through the
separately installed openScale-sync and Health Connect; uric acid remains local to openScale. The overview categories and charts are in development: category aggregation
filters raw measurements before calculating averages and counts. The UI has not yet been tested
on a device.

Clinical provider inputs use canonical `mm[Hg]` for blood pressure and `mg/dL` for glucose and
uric acid, with finite positive values. An omitted unit is accepted for older senders; an explicitly
different unit is rejected.

If an older installation has a custom field whose CSV column matches one of these new types,
exports use `identity:user.…` and `identity:builtin.…` headers to keep the values separate.
An older CSV with an ambiguous unqualified header is rejected before import; rename that header
to the correct identity shown in the error message and import it again.

<b>Note:</b> don't worry if you think the list is too long: metrics you don't use can be disabled and hidden.

# Other features :zap:
- Resizable widget to show the latest measurement on the home screen
- Configure your weight unit: kg, lb or st
- Set a goal to help keep your diet
- Displays all your data on a chart and in a table to track your progress
- Evaluates measurements and gives a quick visual feedback to show you if you're within or outside the recommended range given your age, sex, height etc.
- Import or export your data from/into a CSV (comma separated value) file
- Supports body fat, body water and lean body mass estimations based on scientific publications. Useful if your scale doesn't support those measurements.
- Support for multiple users
- Support for assisted weighing (e.g. for babies or pets)
- Support for people with amputations
- Partially or fully translated, see [weblate project site](https://hosted.weblate.org/projects/openscale/#languages) for the full list
- Optional dark theme selectable

# Privacy :lock:
This app has no ads and requests no unnecessary permissions. The location permission is only needed to find a Bluetooth scale. Once found the permission can be revoked (or never granted if Bluetooth isn't used).

openScale doesn't send any data to a cloud and not having permission to access the internet is a strong guarantee of that.

If you want to synchronize your openScale measurements with external services, you can install [openScale sync](https://github.com/oliexdev/openScale-sync). Health Connect is a device-local data exchange layer, not cloud backup. This fork's openScale-sync can write backups through Android's folder picker to a local folder or a storage provider exposed by an installed cloud app; it requires no Google OAuth and accesses only the selected folder.

# Questions & Issues :thinking:

For general usage, see the upstream [FAQ](https://github.com/oliexdev/openScale/wiki/Frequently-Asked-Questions-(FAQ)) and [wiki](https://github.com/oliexdev/openScale/wiki). Report fork-specific issues to this fork's maintainers, not to the upstream project.

# Donations :heart:

If you would like to support this project's further development, the creator of this project or the continuous maintenance of this project, feel free to donate via [![PayPal Donation](https://img.shields.io/badge/PayPal-00457C?style=for-the-badge&logo=paypal&logoColor=white)](https://www.paypal.com/cgi-bin/webscr?cmd=_s-xclick&hosted_button_id=H5KSTQA6TKTE4&source=url) or become a [![GitHub Sponsor](https://img.shields.io/badge/sponsor-30363D?style=for-the-badge&logo=GitHub-Sponsors&logoColor=#white)](https://github.com/sponsors/oliexdev). Your donation is highly appreciated. Thank you!

# Contributing :+1:

If you found a bug, have an idea how to improve the openScale app or have a question, please create new issue or comment existing one. If you would like to contribute code, fork the repository and send a pull request.

If you want to help to support your Bluetooth scale please see [How-to support a new scale](https://github.com/oliexdev/openScale/wiki/How-to-support-a-new-scale) for further information.

If you want to help to translate the app in your language please see [here](https://github.com/oliexdev/openScale/wiki/Frequently-Asked-Questions-(FAQ)#why-is-my-language-xyz-is-missing-or-incomplete)

# Screenshots :eyes:

<table>
  <tr>
    <th>
        <a href="docs/screens/1_overview.png" target="_blank">
        <img src='docs/screens/1_overview.png' width='200px' alt='image missing' /> </a>
    </th>
    <th>
        <a href="docs/screens/2_bluetooth.png" target="_blank">
        <img src='docs/screens/2_bluetooth.png' width='200px' alt='image missing' /> </a>
    </th>
    <th>
        <a href="docs/screens/3_chart.png" target="_blank">
        <img src='docs/screens/3_chart.png' width='200px' alt='image missing' /> </a>
    </th>
    <th>
        <a href="docs/screens/4_insights.png" target="_blank">
        <img src='docs/screens/4_insights.png' width='200px' alt='image missing' /> </a>
    </th>
  </tr>
  <tr>
    <th>
        <a href="docs/screens/5_statistics.png" target="_blank">
        <img src='docs/screens/5_statistics.png' width='200px' alt='image missing' /> </a>
    </th>
    <th>
        <a href="docs/screens/6_body_metrics.png" target="_blank">
        <img src='docs/screens/6_body_metrics.png' width='200px' alt='image missing' /> </a>
    </th>
    <th>
        <a href="docs/screens/7_table.png" target="_blank">
        <img src='docs/screens/7_table.png' width='200px' alt='image missing' /> </a>
    </th>
    <th>
        <a href="docs/screens/8_languages_themes.png" target="_blank">
        <img src='docs/screens/8_languages_themes.png' width='200px' alt='image missing' /> </a>
    </th>
  </tr>
</table>

<table>
  <tr>
    <th>
        <a href="docs/screens/tablet.png" target="_blank">
        <img src='docs/screens/tablet.png' width='408px' alt='image missing' /> </a>
    </th>
    <th>
        <a href="docs/screens/tablet_settings.png" target="_blank">
        <img src='docs/screens/tablet_settings.png' width='408px' alt='image missing' /> </a>
    </th>
  </tr>
</table>

# License :page_facing_up:

openScale is licensed under the GPL v3, see LICENSE file for full notice.

    Copyright (C) 2025  olie.xdev <olie.xdeveloper@googlemail.com>

    This program is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 3 of the License, or
    (at your option) any later version.

    This program is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with this program.  If not, see <http://www.gnu.org/licenses/>
