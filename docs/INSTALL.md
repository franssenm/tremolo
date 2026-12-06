# Installing Tremolo without a computer

This guide is for people who want to use Tremolo and do not want to build it themselves. You
need an Android phone, a Wear OS watch, and about twenty minutes. Nothing here can damage your
phone or watch, and every step can be undone.

Tremolo has two parts: an app on the phone and an app on the watch. The phone part is easy.
The watch part takes more steps, because a watch cannot open a downloaded file by itself. A
free helper app on the phone, Wear Installer 2, sends the watch app across.

If a step does not work, see [When it does not work](#when-it-does-not-work) at the end.

## Before you start

- Phone and watch must be on **the same Wi-Fi network**. Mobile data is not enough: if Wi-Fi is
  off on the phone, the phone cannot find the watch.
- Charge the watch to at least half.
- The names of menus differ a little between watch brands. The names below are those of a
  Google Pixel Watch.

## Part 1: the phone app

1. On the phone, open the download page:
   <https://github.com/franssenm/tremolo/releases>
2. Under **Assets** of the newest version, tap the file whose name starts with `tremolo-phone`. Also tap the file
   whose name starts with `tremolo-watch`; you need it in part 3. Both land in the phone's
   Download folder.
3. Open the downloaded `tremolo-phone` file. Android asks once whether your browser may install
   apps. Allow it, then tap **Install**.

## Part 2: prepare the watch

You do this once. It switches on a connection that is normally hidden.

1. On the watch, open **Settings → System → About → Versions**.
2. Tap **Build number** seven times, until the watch says you are now a developer.
3. Go back to **Settings** and open **Developer options**, which has now appeared.
4. Switch on **ADB debugging**.
5. Switch on **Wireless debugging** and open it. The watch shows an address with a port, such
   as `192.168.1.20:34219`. The part before the colon is the watch's address; the number after
   it is the **connection port**.

Leave this screen open. The watch closes the connection when it goes to sleep, so tap the
screen now and then to keep it awake.

## Part 3: send the watch app across

1. On the phone, install **Wear Installer 2** from the Play Store and open it.

2. At the bottom of its first screen, replace the address by your watch's address (the part
   before the colon, such as `192.168.1.20`) and tap **Done**. A list of apps appears; ignore
   it. This step matters: without it, the next steps fail without telling you why.

3. Tap the three dots at the top right and choose **Pair with watch**, then tap **Enable**.

4. On the watch, in the Wireless debugging screen, tap **Pair new device**. The watch shows a
   six-digit code and another address with a different port, the **pairing port**.

5. On the phone, type the code, a space, and the pairing port, for example `816969 33443`, and
   tap **Done**.

   ![The pairing box in Wear Installer 2](install/2-pairing-code.png)

6. When pairing has worked, the first screen comes back with a second box behind the address.
   Type the **connection port** from part 2 there (not the pairing port) and tap **Done**.

   ![Address and connection port](install/1-address-and-port.png)

7. Tap **Custom APK** at the top. Choose **Download** and tap the `tremolo-watch` file.

8. Wear Installer 2 shows the name Tremolo and "This apk file is for WearOS". Tap **Continue**.

   ![The file is recognised](install/3-file-recognised.png)

9. When it says "Watch is connected", tap **Install** and wait about half a minute for
   "Success: apk installed on watch".

   ![Installed](install/4-installed.png)

10. Tap **Finish**.

## Part 4: finish up

1. On the watch, switch **Wireless debugging** off again in Developer options. It is not needed
   any more and uses battery.
2. Open Tremolo on the watch. Allow notifications, and tap **Allow alarms** if the watch shows
   that button.
3. Open Tremolo on the phone and follow the welcome screen.

Wear Installer 2 can be removed from the phone afterwards.

## When it does not work

- **Nothing happens after typing the pairing code.** Wear Installer 2 does not say when pairing
  fails. The usual causes: Wi-Fi is off on the phone; the watch's address was not entered and
  confirmed with Done first (part 3, step 2); or the pairing screen on the watch was closed, in
  which case open **Pair new device** again and use the new code and port.
- **"Watch is connected" does not appear.** The connection port changes every time Wireless
  debugging is switched on. Read it again from the watch and enter it again (part 3, step 6).
- **The watch's address is not shown.** Leave Developer options and open it again, and check
  that the watch is on Wi-Fi.
- **It still does not work.** Restart the phone and the watch and start again from part 2,
  step 5.

## Updating later

Tremolo does not update itself. For a newer version, download both files again and repeat
part 1, step 3 and all of part 3. Your measurements are kept.

## Good to know

- Both files must come from the same download page. The phone and the watch app only talk to
  each other when they carry the same signature.
- Everything Tremolo records stays on your phone.
- Tremolo has not been certified as a medical device and has not been clinically validated.
  Use it as an aid to a conversation with your clinician.
