# Family TV

A home screen and a phone remote for our TV, designed, directed and built by De Wet Luus, using AI-assisted development tools.

- **Home screen**: plants, warm colours and an orb that moves while the Google Assistant listens. When the games console turns on, it takes over the screen and offers a button straight to it.
- **Phone remote**: a page the TV serves on the home Wi-Fi. Arrows, volume, inputs, apps, typing and asking Google, from any phone in the house.
- **House rules**: ten minutes of YouTube Shorts a day, and apps that close when you leave them.

[See the animation](design/orb-preview.html): download the file and open it in a browser.

## Turning it on and off

Off means Google's own home screen, with no Shorts limit and no apps being closed. The phone remote keeps working either way.

- **On a phone at home**: the round arrow on the remote, then "Turn our TV look off" (or on).
- **On the laptop at home**: `setup/TV-ON-OFF.cmd`. This one also turns the TV's extra apps back on.
- **From anywhere**: change `on` to `off` in [switch.json](https://github.com/Thelaw247/family-tv/edit/main/switch.json) and save. The TV looks every few minutes while it is awake. It obeys each change once, so people at home can still switch it back.

## Status

It ran on an RCA 4K Google TV (Android 11) on 27 December 2026.

The code here is newer than the release and has not run on a TV yet. It has the phone and from-anywhere switches, a lighter takeover animation, quicker console detection, a fix for asking Google, and a button for adding a Bluetooth remote. `setup/8-TV-CHECK.cmd` tries most of it.

## What is where

| Folder | What it is |
| --- | --- |
| `home-screen/` | The Android app for the home screen |
| `phone-remote/` | The Android app that runs the remote |
| `setup/` | Windows scripts, numbered in the order to run them, and `TV-ON-OFF` |
| `switch.json` | The on and off switch the TV reads |
| `design/` | The animation preview, the program that grows the veins, and the source of the remote's page |

## Putting it back on a TV

On a Windows laptop on the same Wi-Fi, with Network debugging on in the TV's Developer options:

1. Get [Clean Your TV](https://github.com/Gathin23/cleanyourtv) at commit `eb7624e` into `Documents\cleanyourtv`.
2. Replace its `launcher` folder with `home-screen` from here, renamed to `launcher`.
3. Copy `phone-remote` to `Documents\tv-remote`.
4. In the `setup` files, change `192.168.1.50` to your TV's address. `home-screen/app/src/main/res/values/config.xml` has a place for your latitude and longitude, for sunrise and sunset.
5. Run `1-SCAN`, `2-CLEAN`, `3-BUILD` and `4-INSTALL`. `debloat.txt` lists what `2-CLEAN` turns off, chosen for this one TV: read it first.

A picture for the console goes in `setup/xbox.png`. Without one, the orb shows a controller.

`9-BACK-TO-NORMAL.cmd` takes everything off again and checks the TV afterwards.

A TV with the remote on it checks this page's releases for new versions. They only install over versions signed with the same key, and that key is not in this repo.

## Built on

Two open source projects, both under the MIT License:

- [Clean Your TV](https://github.com/Gathin23/cleanyourtv), Copyright (c) 2026 Gathin (the home screen)
- [Webmote](https://github.com/maxhayim/webmote), Copyright (c) 2026 maxhayim (the phone remote)

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.

---

The Outfit typeface in launcher/app/src/main/res/font/outfit.ttf is copyright
The Outfit Project Authors and licensed under the SIL Open Font License 1.1,
see launcher/FONT-LICENSE-OFL.txt.

Not made by or connected to Google, Microsoft, or any streaming service.
