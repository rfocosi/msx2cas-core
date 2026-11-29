# msx2cas-core
Converts MSX files to cassette audio to play on MSX hardware.

It was developed in Java (now requires Java 17+) to make possible to run it on Windows/MacOS/Linux. For contributor workflow, see [Repository Guidelines](AGENTS.md).

This core is used on Android app MSX2Cas:
[MSX2Cas on Google Play](https://play.google.com/store/apps/details?id=br.com.dod.msx2cas)

This project has as reference CasLink2 (Thanks Alexey Podrezov):

http://www.finnov.net/~wierzbowsky/caslink2.htm

## Binary files

You can just download the compiled files for use (to run it requires Java 17):

[Binary Releases](https://github.com/rfocosi/msx2cas-core/releases/)

## Source requirements

- Java 17 or higher (tested up to JDK 25)
- Maven 3.x

## Building and testing

Compile and package all artifacts (`jar-with-dependencies`, Linux `msx2cas`, Windows `msx2cas.exe`, and release archives) from the repository root:

```bash
mvn clean package
```

## CLI usage

`msx2cas` uses three explicit subcommands: `play`, `convert`, and `record`. Run `msx2cas --help` or `msx2cas <command> --help` for details.

### Stream audio (`play`)

```bash
java -jar msx2cas-cmd/target/msx2cas-cmd-9.0.0-jar-with-dependencies.jar play [options] <input-file> [<input-file>...]
```

- `-p`, `--profile <compatible|default|fastest>`: Conversion preset (`compatible`: `1200 bps`, `44100 Hz`; `default`: `2400 bps`, `44100 Hz`; `fastest`: `2400 bps` Stage-1 + `48000 Hz` + Stage-2 `-f` turbo for ROM/BIN). Preserves native `.tsx` timing when omitted; explicit advanced flags (`-b`, `-s`, `-f`) override profile defaults
- `-i`, `--invert-waveform`: Invert waveform (fix playback on some soundcards)
- `-r`, `--reset`: Reset MSX after loading a ROM
- `-m`, `--megarom [<auto|konami4|konami5|ascii8|ascii16>]`: Load MegaROM (> 49 KB) into a MegaRAM cartridge (port `0x8E`); optionally force mapper type (default: `auto`)
- `-f`, `--turbo`, `--fast-load`: Enable Stage-2 Z80 PWM turbo loader for ROM and BIN files
- `-b`, `--bps <1200|2400|3000>`: Stage-1 / standard tape speed in bps (default: `2400`; preserves native timing for `.tsx` inputs when omitted)
- `-s`, `--sr <11025|22050|33075|44100|48000>`: Audio output sample rate in Hz (default: `44100`; use `-s 33075` for fastest Stage-2 `-f`/`--turbo` playback speed)

Playback controls: `SPACE` (start/pause/resume), `ESC` (stop), `HOME` (restart).

### Convert files (`convert`)

```bash
java -jar msx2cas-cmd/target/msx2cas-cmd-9.0.0-jar-with-dependencies.jar convert [options] <input-file> [<input-file>...]
```

- `-t`, `--tsx [<output-file>]`: Write a TSX (TZX 1.21 / `#4B`) file (`<output-file>` or first 6 characters of `<input-file>`); **default** when no output format flag is specified. Preserves native TSX timing when input is `.tsx` and `-b`/`--bps` is omitted; supports `-f`/`--turbo` Stage-2 `#11` encoding
- `-w`, `--wav [<output-file>]`: Write a WAV file (`<output-file>` or first 6 characters of `<input-file>`); renders `#20` Stop-the-Tape markers as 4s silence
- `-c`, `--cas [<output-file>]`: Write a CAS file (`<output-file>` or first 6 characters of `<input-file>`); cannot combine with `-f`/`--turbo`, `-t`/`--tsx`, or `-w`/`--wav`
- `-p`, `--profile <compatible|default|fastest>`: Conversion preset (same as `play`)
- `-i`, `--invert-waveform`, `-r`, `--reset`, `-m`, `--megarom [<mapper>]`, `-f`, `--turbo`, `-b`, `--bps <rate>`, `-s`, `--sr <rate>`: Same conversion options as `play`

`.wav` PCM files (8-bit unsigned / 16-bit signed LE, mono or stereo) are also accepted as `<input-file>` to demodulate into `.tsx` (`#4B` KCS + `#15` fallback) or `.cas`.

### Live audio recording (`record`)

Capture MSX cassette audio directly from a line-in/microphone input into `.tsx` or `.cas`:

```bash
java -jar msx2cas-cmd/target/msx2cas-cmd-9.0.0-jar-with-dependencies.jar record [options]
```

- `--list-devices`: List available audio input devices and exit
- `--device <index|name>`: Select audio input device by 0-based index or name substring
- `-t`, `--tsx [<output-file>]`: Write TSX output (default: `recording.tsx`; falls back to `#15` Direct Recording on non-KCS or noisy blocks)
- `-c`, `--cas [<output-file>]`: Write CAS output (default: `recording.cas`; best-effort KCS recovery with warnings)
- `--save-wav [<output-file>]`: Also save raw captured 16-bit mono WAV audio
- `--silence-timeout <seconds>`: Auto-stop after N seconds of silence following the first detected signal (default: `10` seconds)
- `--silence-timeout-disabled`: Disable automatic silence timeout (stop manually with `ESC` or `ENTER`)
- `-b`, `--bps <1200|2400|3000>`: Optional KCS speed hint (auto-detected when omitted)
- `-s`, `--sr <11025|22050|33075|44100|48000>`: Capture sample rate in Hz (default: `44100`)
- `-i`, `--invert-waveform`: Invert captured waveform polarity

Controls during recording: `SPACE` (start/pause), `ESC` or `ENTER` (stop and save).
