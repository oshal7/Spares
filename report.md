# Kharcha 1.2.0: Home, privacy and widget

## A. Version on the phone now (1.1.0) with data
- PASS: 1.1.0 installs
  SMS delivered after 18s: Sent Rs.25.00 From HDFC Bank A/C *1234 To TEA STALL On 01/12
  SMS delivered after 8s: ICICI Bank Acct XX123 debited for Rs 1200.00 on 01-Dec-26; S
  SMS delivered after 4s: Rs.60.00 spent on HDFC Bank Card x1234 at CHAI POINT on 2026
  spends saved by 1.1.0: 3

## B. Update to 1.2.0
- PASS: 1.2.0 installs over 1.1.0
  version now: 1.2.0 (build 12)
- PASS: All 3 spends kept
- PASS: Tags kept

## C. Home
  screenshot: shots/01_home_hidden.png
- PASS: Amounts hidden by default
- PASS: To-tag section shows (2 untagged)
- PASS: Home no longer shows the full list
  screenshot: shots/02_home_revealed.png
- PASS: Eye reveals the month total (₹1,285)
- PASS: One tap on Home tagged a spend
  screenshot: shots/03_home_after_inline_tag.png
  screenshot: shots/04_home_all_tagged.png
- PASS: To-tag section disappears when nothing needs tagging

## D. Amounts hide again after leaving the app
- PASS: Hidden again after going home and coming back

## E. All spends, by day
  screenshot: shots/05_all_spends.png
- PASS: Day header shown
- PASS: Select still works in All spends

## F. Privacy settings
  screenshot: shots/06_privacy_settings.png
- PASS: Privacy settings open

## G. Widget on the home screen
  SMS delivered after 3s: Rs.80.00 debited from A/c XX1234 to VPA ramu.auto@ybl UPI Re
  SMS delivered after 1s: Rs.450.00 spent on HDFC Bank Card x1234 at MEDPLUS PHARMACY 
- PASS: Lock-screen version of the notification is private
  screenshot: shots/07_widget_private.png
- PASS: Widget placed on the home screen by the test
- PASS: Widget shows only a count, no shop names
- PASS: Widget shows no amounts
  screenshot: shots/08_widget_revealed.png
- PASS: Widget eye reveals shops and amounts
- PASS: Tag button on the widget tagged the spend
  screenshot: shots/09_widget_after_tag.png

## H. Crashes
- PASS: No crashes

## Result: 21 passed, 0 failed