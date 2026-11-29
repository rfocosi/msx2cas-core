package br.com.dod.vcas;

final class CliHelp {
    private static final String PROFILES = "compatible, default, fastest";
    private static final String SPEEDS = "1200, 2400, 3000";
    private static final String SAMPLE_RATES = "11025, 22050, 33075, 44100, 48000";

    private CliHelp() {}

    static void printUsage(Subcommand subcommand) {
        if (subcommand == null) {
            printGlobalUsage();
            return;
        }
        switch (subcommand) {
            case PLAY -> printPlayUsage();
            case CONVERT -> printConvertUsage();
            case RECORD -> printRecordUsage();
        }
    }

    static void printGlobalUsage() {
        System.out.println("""
                Usage: msx2cas <command> [options]

                Commands:
                  play                              Stream MSX cassette audio to the default sound interface
                  convert                           Convert MSX files to TSX (default), WAV, or CAS
                  record                            Capture live MSX cassette audio to TSX or CAS

                Run 'msx2cas <command> --help' or 'msx2cas help <command>' for command-specific options.""");
    }

    static void printPlayUsage() {
        System.out.println("""
                Usage: msx2cas play [options] <input-file> [<input-file>...]

                Profiles:
                  -p, --profile <name>              Conversion preset (%s; default: default; preserves native timing for TSX input when omitted)
                                                      compatible: 1200 bps, 44100 Hz, standard loader
                                                      default:    2400 bps, 44100 Hz, standard loader
                                                      fastest:    2400 bps Stage-1, 48000 Hz, Stage-2 turbo (ROM/BIN)

                Options (override profile defaults):
                  -i, --invert-waveform             Invert waveform (fix playback on some soundboards)
                  -r, --reset                       Reset MSX after loading a ROM
                  -m, --megarom [<mapper>]          Load MegaROM into MegaRAM cartridge (port 0x8E);
                                                    optional mapper: auto, konami4, konami5, ascii8, ascii16 (default: auto)
                  -f, --turbo, --fast-load          Enable Stage-2 Z80 PWM turbo loader for ROM and BIN files
                  -b, --bps <rate>                  Tape speed in bps (%s; default: 2400; preserves native timing for TSX input when omitted)
                  -s, --sr <rate>                   Audio output sample rate in Hz (%s; default: 44100)
                  -h, --help                        Show this help message and exit

                <input-file>: A ROM, BIN, LDR, MX1, MX2, CAS, TSX, WAV, BAS (tokenized or ASCII) file
                Playback controls: [SPACE] Start/Pause | [ESC] Stop | [HOME] Restart""".formatted(
                PROFILES, SPEEDS, SAMPLE_RATES));
    }

    static void printConvertUsage() {
        System.out.println("""
                Usage: msx2cas convert [options] <input-file> [<input-file>...]

                Output format options (default: -t/--tsx):
                  -t, --tsx [<output-file>]         Write a TSX file with <output-file> name OR with file token name (default)
                  -w, --wav [<output-file>]         Write a WAV file with <output-file> name OR with file token name
                  -c, --cas [<output-file>]         Write a CAS file with <output-file> name OR with file token name (cannot combine with -f/--turbo or -p fastest)

                Profiles:
                  -p, --profile <name>              Conversion preset (%s; default: default; preserves native timing for TSX input when omitted)
                                                      compatible: 1200 bps, 44100 Hz, standard loader
                                                      default:    2400 bps, 44100 Hz, standard loader
                                                      fastest:    2400 bps Stage-1, 48000 Hz, Stage-2 turbo (ROM/BIN)

                Advanced options (override profile defaults):
                  -i, --invert-waveform             Invert waveform (fix playback on some soundboards)
                  -r, --reset                       Reset MSX after loading a ROM
                  -m, --megarom [<mapper>]          Load MegaROM into MegaRAM cartridge (port 0x8E);
                                                    optional mapper: auto, konami4, konami5, ascii8, ascii16 (default: auto)
                  -f, --turbo, --fast-load          Enable Stage-2 Z80 PWM turbo loader for ROM and BIN files (cannot combine with -c/--cas)
                  -b, --bps <rate>                  Tape speed in bps (%s; default: 2400; preserves native timing for TSX input when omitted)
                  -s, --sr <rate>                   Audio output sample rate in Hz (%s; default: 44100)
                  -h, --help                        Show this help message and exit

                <input-file>: A ROM, BIN, LDR, MX1, MX2, CAS, TSX, WAV (demodulated into TSX or CAS), BAS (tokenized or ASCII) file""".formatted(
                PROFILES, SPEEDS, SAMPLE_RATES));
    }

    static void printRecordUsage() {
        System.out.println("""
                Usage: msx2cas record [options]

                Options:
                  --list-devices                    List available audio input devices and exit
                  --device <index|name>             Select audio input device by index or name substring
                  -t, --tsx [<output-file>]         Write TSX output (default: recording.tsx)
                  -c, --cas [<output-file>]         Write CAS output (default: recording.cas)
                  --save-wav [<output-file>]        Also save raw captured audio as 16-bit WAV
                  --silence-timeout <seconds>       Auto-stop after N seconds of silence (default: 10s after first signal)
                  --silence-timeout-disabled        Disable automatic silence timeout (stop manually with ESC/ENTER)
                  -b, --bps <rate>                  Optional KCS speed hint (%s; auto-detected when omitted)
                  -s, --sr <rate>                   Capture sample rate in Hz (%s; default: 44100)
                  -i, --invert-waveform             Invert captured waveform polarity
                  -h, --help                        Show this help message and exit

                Recording controls: [SPACE] Start/Pause | [ESC] or [ENTER] Stop & Save""".formatted(
                SPEEDS, SAMPLE_RATES));
    }
}
