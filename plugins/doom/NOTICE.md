# Third-Party Notice

This plugin embeds a modified version of **Mocha Doom** (https://github.com/AXDOOMER/mochadoom),
a pure-Java Doom source port licensed under the GNU General Public License v3.0 (GPL-3.0).

- Full license text: `LICENSE.MOCHADOOM.txt`
- Modifications for SysHelper:
  - Embedded Swing framebuffer rendering (no external `JFrame` or popup dialogs)
  - Replaced `System.exit` calls with `mochadoom.DoomExitException` so quitting or errors never terminate the host JVM
  - Host-controlled mute-by-default audio, pause/resume, clean stop/restart lifecycle, and redirected config/save directories
  - Additional gameplay key bindings (Arrow Up/Down, E, F, Left Shift) alongside classic WASD/Ctrl/Space defaults

No copyrighted game assets (IWAD/PWAD files) are bundled in this plugin. Users supply their own legally obtained WAD files (e.g., from GOG).
