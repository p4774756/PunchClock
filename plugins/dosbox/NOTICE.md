# Third-Party Notice

This plugin embeds a modified version of **jDOSBox** (https://github.com/Tennessene/jDOSBox, v0.74.31),
a pure-Java port of DOSBox licensed under the GNU General Public License v2.0 (GPL-2.0).

- Full license text: `LICENSE.JDOSBOX.txt`
- Modifications for SysHelper:
  - Embedded Swing framebuffer rendering via `jdos.sdl.GUI` (4:3 aspect-ratio scaling, no external `JFrame`)
  - Removed all `System.exit` calls so quitting DOS or emulator errors never terminate the host JVM
  - Host-controlled mute-by-default audio (`AudioLayer.hostMuted`), clean pause/resume (`MainBase.hostPaused`), and clean stop/destroy lifecycle
  - Excluded unused Windows emulation (`jdosbox-win`) and pcap (`jdosbox-pcap`) modules to keep the plugin compact

This plugin also shades **Javassist** (Apache-2.0 / MPL-1.1 / LGPL-2.1) required by jDOSBox's dynamic recompiler.

No copyrighted game files are bundled in this plugin. Users supply their own legally obtained DOS game folders (e.g., from GOG).
