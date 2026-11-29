package br.com.dod.vcas;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.stream.Collectors;

import br.com.dod.vcas.model.MapperType;
import br.com.dod.vcas.model.SampleRate;
import br.com.dod.vcas.model.TapeProfile;
import br.com.dod.vcas.model.TapeSpeed;
import br.com.dod.vcas.util.FileCommons;

class Params {
    private Subcommand subcommand;
    private TapeProfile profile = TapeProfile.DEFAULT;
    private boolean resetRom;
    private boolean megaRam;
    private MapperType mapperType = MapperType.AUTO;
    private TapeSpeed tapeSpeed;
    private SampleRate sampleRate = SampleRate.DEFAULT;
    private boolean inverted;
    private boolean turbo;
    private RecordConfig recordConfig;

    private final List<ConvertFile> files = new ArrayList<>();

    Params(String[] args) {
        printVersion();

        if (args == null || args.length < 1) {
            CliHelp.printGlobalUsage();
            return;
        }

        if ("-h".equals(args[0]) || "--help".equals(args[0])) {
            CliHelp.printGlobalUsage();
            return;
        }

        if ("help".equalsIgnoreCase(args[0])) {
            if (args.length >= 2) {
                Subcommand target = Subcommand.fromToken(args[1]);
                if (target != null) {
                    CliHelp.printUsage(target);
                } else {
                    System.out.println("Error: Unknown command '" + args[1] + "'.");
                    CliHelp.printGlobalUsage();
                }
            } else {
                CliHelp.printGlobalUsage();
            }
            return;
        }

        Subcommand cmd = Subcommand.fromToken(args[0]);
        if (cmd == null) {
            if (args[0].startsWith("-") || hasInputExtension(args[0])) {
                System.out.println("Error: Missing subcommand. Use 'play', 'convert', or 'record'.");
            } else {
                System.out.println("Error: Unknown command '" + args[0] + "'.");
            }
            CliHelp.printGlobalUsage();
            return;
        }

        this.subcommand = cmd;
        switch (cmd) {
            case PLAY -> parseTapeArgs(args, false);
            case CONVERT -> parseTapeArgs(args, true);
            case RECORD -> this.recordConfig = parseRecordArgs(args);
        }
    }

    private void parseTapeArgs(String[] args, boolean isConvert) {
        Subcommand currentCmd = isConvert ? Subcommand.CONVERT : Subcommand.PLAY;
        try {
            boolean hasProfile = false;
            boolean hasBps = false;
            boolean hasSampleRate = false;
            boolean hasTurbo = false;
            OutputMode outputMode = isConvert ? null : OutputMode.PLAY;
            String customOutputName = "";
            LinkedHashSet<String> inputFiles = new LinkedHashSet<>();
            boolean seenInputFile = false;

            for (int i = 1; i < args.length; i++) {
                String arg = args[i];
                if ("-h".equals(arg) || "--help".equals(arg)) {
                    CliHelp.printUsage(currentCmd);
                    files.clear();
                    return;
                }
                if (seenInputFile) {
                    if (arg.startsWith("-")) {
                        throw new IllegalArgumentException("Options must precede input files: " + arg);
                    }
                    inputFiles.add(arg);
                    continue;
                }

                switch (arg) {
                    case "-p", "--profile" -> {
                        if (i + 1 >= args.length) {
                            throw new IllegalArgumentException("Missing profile after " + arg);
                        }
                        this.profile = TapeProfile.fromToken(args[++i]);
                        hasProfile = true;
                    }
                    case "-i", "--invert-waveform" -> this.inverted = true;
                    case "-r", "--reset" -> this.resetRom = true;
                    case "-f", "--turbo", "--fast-load" -> {
                        this.turbo = true;
                        hasTurbo = true;
                    }
                    case "-m", "--megarom" -> {
                        this.megaRam = true;
                        if (i + 1 < args.length) {
                            String next = args[i + 1];
                            if (!next.startsWith("-") && !hasInputExtension(next)) {
                                this.mapperType = MapperType.fromString(next);
                                i++;
                            }
                        }
                    }
                    case "-s", "--sr" -> {
                        if (i + 1 >= args.length) {
                            throw new IllegalArgumentException("Missing sample rate after " + arg);
                        }
                        this.sampleRate = SampleRate.fromString(args[++i]);
                        hasSampleRate = true;
                    }
                    case "-b", "--bps" -> {
                        if (i + 1 >= args.length) {
                            throw new IllegalArgumentException("Missing bps after " + arg);
                        }
                        this.tapeSpeed = TapeSpeed.fromToken(args[++i]);
                        hasBps = true;
                    }
                    case "-w", "--wav", "-c", "--cas", "-t", "--tsx" -> {
                        if (!isConvert) {
                            throw new IllegalArgumentException("Unknown option for play: " + arg);
                        }
                        OutputMode requested = switch (arg) {
                            case "-w", "--wav" -> OutputMode.WAV;
                            case "-c", "--cas" -> OutputMode.CAS;
                            default -> OutputMode.TSX;
                        };
                        if (outputMode != null) {
                            throw new IllegalArgumentException("Cannot combine -w/--wav, -c/--cas, and -t/--tsx");
                        }
                        outputMode = requested;
                        String expectedExt = switch (requested) {
                            case CAS -> ".cas";
                            case TSX -> ".tsx";
                            case WAV -> ".wav";
                            default -> "";
                        };
                        if (i + 1 < args.length - 1) {
                            String next = args[i + 1];
                            boolean looksLikeSpeedToken = next.matches("\\d{4}") || "turbo".equalsIgnoreCase(next);
                            if (!next.startsWith("-")
                                    && (next.toLowerCase(Locale.ROOT).endsWith(expectedExt)
                                            || (!hasInputExtension(next) && !looksLikeSpeedToken))) {
                                customOutputName = next;
                                i++;
                            }
                        }
                    }
                    default -> {
                        if (arg.startsWith("-")) {
                            throw new IllegalArgumentException("Unknown option: " + arg);
                        }
                        seenInputFile = true;
                        inputFiles.add(arg);
                    }
                }
            }

            if (isConvert && outputMode == null) {
                outputMode = OutputMode.TSX;
            }

            if (hasProfile) {
                if (!hasBps && outputMode != OutputMode.CAS) {
                    this.tapeSpeed = this.profile.tapeSpeed();
                }
                if (!hasSampleRate) {
                    this.sampleRate = this.profile.sampleRate();
                }
                if (!hasTurbo) {
                    this.turbo = this.profile.turbo();
                }
            } else if (!hasBps && outputMode != OutputMode.CAS) {
                this.tapeSpeed = TapeSpeed.BPS_2400;
            }

            if (outputMode == OutputMode.CAS && this.turbo) {
                throw new IllegalArgumentException("Cannot combine -f/--turbo and -c/--cas");
            }

            if (inputFiles.isEmpty()) {
                throw new IllegalArgumentException("Missing input files");
            }
            for (String file : inputFiles) {
                if (!hasInputExtension(file)) {
                    throw new IllegalArgumentException("Invalid input file or unexpected argument: " + file);
                }
            }

            if (inputFiles.size() != 1) {
                customOutputName = "";
            }

            populateFiles(inputFiles, customOutputName, outputMode, hasBps || hasProfile);
        } catch (IllegalArgumentException e) {
            System.out.println("Error: " + e.getMessage());
            files.clear();
            CliHelp.printUsage(currentCmd);
        }
    }

    private static boolean hasInputExtension(String value) {
        return value != null && value.matches(".+\\..{2,4}$");
    }

    private static boolean isTsxFile(String fileName) {
        return fileName != null && fileName.toLowerCase(Locale.ROOT).endsWith(".tsx");
    }

    private static boolean isCasFile(String fileName) {
        return fileName != null && fileName.toLowerCase(Locale.ROOT).endsWith(".cas");
    }

    private void populateFiles(
            LinkedHashSet<String> inputFiles,
            String customOutputName,
            OutputMode outputMode,
            boolean hasSpeedOverride) {
        String extension = switch (outputMode) {
            case CAS -> ".cas";
            case TSX -> ".tsx";
            case WAV -> ".wav";
            case PLAY -> "";
        };

        for (String file : inputFiles) {
            if (!hasInputExtension(file)) {
                continue;
            }
            if (outputMode == OutputMode.CAS && isCasFile(file)) {
                continue;
            }
            if (outputMode == OutputMode.TSX && !hasSpeedOverride && !this.turbo && isTsxFile(file)) {
                continue;
            }
            String outName = outputMode == OutputMode.PLAY
                    ? ""
                    : getOutputFilename(file, customOutputName, extension);
            TapeSpeed effectiveSpeed = (isTsxFile(file) && !hasSpeedOverride && !this.turbo) ? null : this.tapeSpeed;
            files.add(new ConvertFile(
                    file,
                    outName,
                    effectiveSpeed,
                    this.sampleRate,
                    this.inverted,
                    this.turbo,
                    outputMode));
        }
    }

    private static String getOutputFilename(String inputFilename, String outputFilename, String extension) {
        String out;
        if (outputFilename.isEmpty()) {
            out = FileCommons.getCasName(inputFilename);
        } else {
            out = outputFilename.replaceFirst("(.+)\\..{1,4}$", "$1");
        }
        return out + extension;
    }

    private String getVersion() {
        try {
            return new BufferedReader(
                    new InputStreamReader(
                            (InputStream) Objects.requireNonNull(getClass().getClassLoader().getResource("version.txt"))
                                    .getContent())
            )
                    .lines().collect(Collectors.joining("\n"));
        } catch (IOException e) {
            e.printStackTrace();
        }
        return "";
    }

    private void printVersion() {
        System.out.println("MSX2Cas v" + getVersion());
    }

    private RecordConfig parseRecordArgs(String[] args) {
        try {
            boolean listDevices = false;
            String deviceSelector = null;
            OutputMode mode = null;
            String outputName = null;
            boolean saveWav = false;
            String saveWavPath = null;
            Integer silenceTimeout = null;
            boolean silenceTimeoutDisabled = false;
            TapeSpeed speedHint = null;
            SampleRate sr = SampleRate.DEFAULT;
            boolean inv = false;

            for (int i = 1; i < args.length; i++) {
                String arg = args[i];
                switch (arg) {
                    case "-h", "--help" -> {
                        CliHelp.printRecordUsage();
                        return null;
                    }
                    case "--list-devices" -> listDevices = true;
                    case "--device" -> {
                        if (i + 1 >= args.length) {
                            throw new IllegalArgumentException("Missing device after " + arg);
                        }
                        deviceSelector = args[++i];
                    }
                    case "-t", "--tsx", "-c", "--cas" -> {
                        OutputMode requested = ("-c".equals(arg) || "--cas".equals(arg))
                                ? OutputMode.CAS
                                : OutputMode.TSX;
                        if (mode != null) {
                            throw new IllegalArgumentException("Cannot combine -t/--tsx and -c/--cas");
                        }
                        mode = requested;
                        if (i + 1 < args.length && !args[i + 1].startsWith("-")) {
                            outputName = args[++i];
                        }
                    }
                    case "--save-wav" -> {
                        saveWav = true;
                        if (i + 1 < args.length && !args[i + 1].startsWith("-")) {
                            saveWavPath = args[++i];
                        }
                    }
                    case "--silence-timeout" -> {
                        if (i + 1 >= args.length) {
                            throw new IllegalArgumentException("Missing seconds after " + arg);
                        }
                        int parsed;
                        try {
                            parsed = Integer.parseInt(args[++i]);
                        } catch (NumberFormatException nfe) {
                            throw new IllegalArgumentException("Invalid silence timeout: " + args[i]);
                        }
                        if (parsed <= 0) {
                            throw new IllegalArgumentException("Silence timeout must be positive: " + parsed);
                        }
                        silenceTimeout = parsed;
                    }
                    case "--silence-timeout-disabled" -> silenceTimeoutDisabled = true;
                    case "-s", "--sr" -> {
                        if (i + 1 >= args.length) {
                            throw new IllegalArgumentException("Missing sample rate after " + arg);
                        }
                        sr = SampleRate.fromString(args[++i]);
                    }
                    case "-b", "--bps" -> {
                        if (i + 1 >= args.length) {
                            throw new IllegalArgumentException("Missing bps after " + arg);
                        }
                        speedHint = TapeSpeed.fromToken(args[++i]);
                    }
                    case "-i", "--invert-waveform" -> inv = true;
                    default -> throw new IllegalArgumentException("Unknown record option: " + arg);
                }
            }

            if (silenceTimeout != null && silenceTimeoutDisabled) {
                throw new IllegalArgumentException("Cannot combine --silence-timeout and --silence-timeout-disabled");
            }

            OutputMode effectiveMode = mode != null ? mode : OutputMode.TSX;
            String defaultExt = effectiveMode == OutputMode.CAS ? ".cas" : ".tsx";
            String effectiveOut = (outputName != null && !outputName.isBlank())
                    ? outputName
                    : "recording" + defaultExt;
            if (!effectiveOut.toLowerCase(Locale.ROOT).endsWith(defaultExt)) {
                effectiveOut = effectiveOut.replaceAll("(.+)\\..{1,4}$", "$1") + defaultExt;
            }

            String effectiveWav = null;
            if (saveWav) {
                if (saveWavPath != null && !saveWavPath.isBlank()) {
                    effectiveWav = saveWavPath.toLowerCase(Locale.ROOT).endsWith(".wav")
                            ? saveWavPath
                            : saveWavPath + ".wav";
                } else {
                    effectiveWav = effectiveOut.replaceFirst("(.+)\\..{1,4}$", "$1") + ".wav";
                }
            }

            int effectiveTimeout = silenceTimeoutDisabled
                    ? 0
                    : (silenceTimeout != null ? silenceTimeout : RecordConfig.DEFAULT_SILENCE_TIMEOUT_SECONDS);

            this.sampleRate = sr;
            this.tapeSpeed = speedHint;
            this.inverted = inv;

            return new RecordConfig(
                    listDevices,
                    deviceSelector,
                    effectiveMode,
                    effectiveOut,
                    effectiveWav,
                    sr,
                    speedHint,
                    inv,
                    effectiveTimeout);
        } catch (IllegalArgumentException e) {
            System.out.println("Error: " + e.getMessage());
            CliHelp.printRecordUsage();
            return null;
        }
    }

    Subcommand subcommand() {
        return subcommand;
    }

    RecordConfig getRecordConfig() {
        return recordConfig;
    }

    List<ConvertFile> getFiles() {
        return files;
    }

    public TapeProfile profile() {
        return this.profile;
    }

    public boolean resetRom() {
        return this.resetRom;
    }

    public boolean megaRam() {
        return this.megaRam;
    }

    public boolean turbo() {
        return this.turbo;
    }

    public TapeSpeed tapeSpeed() {
        return this.tapeSpeed;
    }

    public SampleRate sampleRate() {
        return this.sampleRate;
    }

    public boolean inverted() {
        return this.inverted;
    }

    public MapperType mapperType() {
        return this.mapperType;
    }
}
