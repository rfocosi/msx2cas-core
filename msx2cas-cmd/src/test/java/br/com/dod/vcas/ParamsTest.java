package br.com.dod.vcas;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

import org.junit.Test;

import br.com.dod.vcas.model.MapperType;
import br.com.dod.vcas.model.SampleRate;
import br.com.dod.vcas.model.TapeProfile;
import br.com.dod.vcas.model.TapeSpeed;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class ParamsTest {

    private static String captureStdout(Runnable action) {
        PrintStream originalOut = System.out;
        ByteArrayOutputStream captured = new ByteArrayOutputStream();
        try {
            System.setOut(new PrintStream(captured, true, StandardCharsets.UTF_8));
            action.run();
        } finally {
            System.setOut(originalOut);
        }
        return captured.toString(StandardCharsets.UTF_8);
    }

    @Test
    public void allParams() {
        String[] args = { "convert", "-i", "-r", "-m", "-w", "out.wav", "-b", "2400", "my.rom" };

        Params params = new Params(args);

        assertEquals(Subcommand.CONVERT, params.subcommand());
        assertTrue(params.resetRom());
        assertTrue(params.megaRam());
        assertFalse(params.turbo());
        assertTrue(params.inverted());
        assertEquals(TapeSpeed.BPS_2400, params.tapeSpeed());
        assertEquals(SampleRate.sr44100, params.sampleRate());
        assertEquals(OutputMode.WAV, params.getFiles().get(0).outputMode());
        assertEquals("my.rom", params.getFiles().get(0).inputName());
        assertEquals("out.wav", params.getFiles().get(0).outputName());
    }

    @Test
    public void generateOutput() {
        String[] args = { "convert", "-r", "-w", "-b", "2400", "my.rom" };

        Params params = new Params(args);

        assertEquals(Subcommand.CONVERT, params.subcommand());
        assertTrue(params.resetRom());
        assertEquals("my.rom", params.getFiles().get(0).inputName());
        assertEquals("my.wav", params.getFiles().get(0).outputName());
        assertEquals(SampleRate.sr44100, params.getFiles().get(0).sampleRate());
    }

    @Test
    public void defaultsTo2400BpsWhenBpsOmittedAndConvertDefaultsToTsx() {
        Params convertDefault = new Params(new String[] { "convert", "my.rom" });
        assertEquals(Subcommand.CONVERT, convertDefault.subcommand());
        assertEquals(1, convertDefault.getFiles().size());
        assertEquals(OutputMode.TSX, convertDefault.getFiles().get(0).outputMode());
        assertEquals("my.tsx", convertDefault.getFiles().get(0).outputName());
        assertEquals(TapeSpeed.BPS_2400, convertDefault.getFiles().get(0).tapeSpeed());
        assertFalse(convertDefault.getFiles().get(0).turbo());

        Params wavDefault = new Params(new String[] { "convert", "-r", "-w", "my.rom" });
        assertTrue(wavDefault.resetRom());
        assertEquals(1, wavDefault.getFiles().size());
        assertEquals(OutputMode.WAV, wavDefault.getFiles().get(0).outputMode());
        assertEquals("my.wav", wavDefault.getFiles().get(0).outputName());
        assertEquals(TapeSpeed.BPS_2400, wavDefault.getFiles().get(0).tapeSpeed());
        assertFalse(wavDefault.getFiles().get(0).turbo());

        Params wavCustomOut = new Params(new String[] { "convert", "-w", "out.wav", "my.rom" });
        assertEquals(1, wavCustomOut.getFiles().size());
        assertEquals(OutputMode.WAV, wavCustomOut.getFiles().get(0).outputMode());
        assertEquals("out.wav", wavCustomOut.getFiles().get(0).outputName());
        assertEquals(TapeSpeed.BPS_2400, wavCustomOut.getFiles().get(0).tapeSpeed());

        Params playSingle = new Params(new String[] { "play", "my.rom" });
        assertEquals(Subcommand.PLAY, playSingle.subcommand());
        assertEquals(1, playSingle.getFiles().size());
        assertEquals(OutputMode.PLAY, playSingle.getFiles().get(0).outputMode());
        assertEquals(TapeSpeed.BPS_2400, playSingle.getFiles().get(0).tapeSpeed());
        assertEquals(SampleRate.sr44100, playSingle.getFiles().get(0).sampleRate());
        assertFalse(playSingle.getFiles().get(0).turbo());

        Params playMulti = new Params(new String[] { "play", "-i", "my.rom", "another.rom" });
        assertEquals(2, playMulti.getFiles().size());
        assertEquals(OutputMode.PLAY, playMulti.getFiles().get(0).outputMode());
        assertEquals(TapeSpeed.BPS_2400, playMulti.getFiles().get(0).tapeSpeed());
        assertEquals(TapeSpeed.BPS_2400, playMulti.getFiles().get(1).tapeSpeed());
        assertTrue(playMulti.getFiles().get(0).inverted());
        assertTrue(playMulti.getFiles().get(1).inverted());
    }

    @Test
    public void multiFiles() {
        String[] args = { "convert", "-i", "-r", "-w", "-b", "2400", "my.rom", "another.rom", "more.rom" };

        Params params = new Params(args);

        assertTrue(params.resetRom());
        assertEquals("my.rom", params.getFiles().get(0).inputName());
        assertEquals("another.rom", params.getFiles().get(1).inputName());
        assertEquals("more.rom", params.getFiles().get(2).inputName());
        assertEquals("my.wav", params.getFiles().get(0).outputName());
        assertEquals("anothe.wav", params.getFiles().get(1).outputName());
        assertEquals("more.wav", params.getFiles().get(2).outputName());
    }

    @Test
    public void multiFilesWithOutputName() {
        String[] args = { "convert", "-i", "-r", "-w", "out.wav", "-b", "2400", "my.rom", "another.rom", "more.rom" };

        Params params = new Params(args);

        assertTrue(params.resetRom());
        assertEquals("my.rom", params.getFiles().get(0).inputName());
        assertEquals("another.rom", params.getFiles().get(1).inputName());
        assertEquals("more.rom", params.getFiles().get(2).inputName());
        assertEquals("my.wav", params.getFiles().get(0).outputName());
        assertEquals("anothe.wav", params.getFiles().get(1).outputName());
        assertEquals("more.wav", params.getFiles().get(2).outputName());
    }

    @Test
    public void megaRamDefaultsToAutoAndAcceptsExplicitMapper() {
        Params autoDefault = new Params(new String[] { "convert", "-m", "-r", "-w", "out.wav", "-b", "2400", "my.rom" });
        assertTrue(autoDefault.megaRam());
        assertEquals(MapperType.AUTO, autoDefault.mapperType());
        assertEquals(1, autoDefault.getFiles().size());

        Params autoBeforeSpeed = new Params(new String[] { "play", "-m", "-b", "2400", "my.rom" });
        assertTrue(autoBeforeSpeed.megaRam());
        assertEquals(MapperType.AUTO, autoBeforeSpeed.mapperType());
        assertEquals(1, autoBeforeSpeed.getFiles().size());

        Params forcedMapper = new Params(
                new String[] { "convert", "-m", "ascii8", "-r", "-w", "out.wav", "-b", "2400", "my.rom" });
        assertTrue(forcedMapper.megaRam());
        assertTrue(forcedMapper.resetRom());
        assertEquals(MapperType.ASCII8, forcedMapper.mapperType());
        assertEquals("my.rom", forcedMapper.getFiles().get(0).inputName());
        assertEquals("out.wav", forcedMapper.getFiles().get(0).outputName());

        Params forcedMapperTurbo = new Params(new String[] { "play", "-m", "konami5", "--turbo", "my.rom" });
        assertTrue(forcedMapperTurbo.megaRam());
        assertTrue(forcedMapperTurbo.turbo());
        assertEquals(MapperType.KONAMI5, forcedMapperTurbo.mapperType());
        assertEquals(TapeSpeed.BPS_2400, forcedMapperTurbo.getFiles().get(0).tapeSpeed());
        assertTrue(forcedMapperTurbo.getFiles().get(0).turbo());
        assertEquals(SampleRate.sr44100, forcedMapperTurbo.getFiles().get(0).sampleRate());

        Params casAuto = new Params(new String[] { "convert", "-c", "-m", "my.rom" });
        assertTrue(casAuto.megaRam());
        assertEquals(MapperType.AUTO, casAuto.mapperType());
        assertEquals(1, casAuto.getFiles().size());
        assertEquals("my.cas", casAuto.getFiles().get(0).outputName());

        Params casForced = new Params(new String[] { "convert", "-c", "-m", "ascii16", "my.rom" });
        assertTrue(casForced.megaRam());
        assertEquals(MapperType.ASCII16, casForced.mapperType());
        assertEquals(1, casForced.getFiles().size());
        assertEquals("my.cas", casForced.getFiles().get(0).outputName());
    }

    @Test
    public void invalidMapperUnknownFlagsAndPositionalBpsFallBackToUsage() {
        Params invalidMapper = new Params(new String[] { "play", "-m", "unknown", "-b", "2400", "my.rom" });
        assertEquals(0, invalidMapper.getFiles().size());

        Params unknownFlag = new Params(new String[] { "play", "-z", "-b", "2400", "my.rom" });
        assertEquals(0, unknownFlag.getFiles().size());

        Params unknownLongFlag = new Params(new String[] { "play", "--unknown", "my.rom" });
        assertEquals(0, unknownLongFlag.getFiles().size());

        Params missingBpsValue = new Params(new String[] { "play", "-b", "my.rom" });
        assertEquals(0, missingBpsValue.getFiles().size());

        Params positionalBps = new Params(new String[] { "play", "2400", "my.rom" });
        assertEquals(0, positionalBps.getFiles().size());

        Params wavPositionalBps = new Params(new String[] { "convert", "-w", "2400", "my.rom" });
        assertEquals(0, wavPositionalBps.getFiles().size());
    }

    @Test
    public void writeCasSingleFileDefaultNameWithoutBps() {
        String[] args = { "convert", "-r", "-c", "my.rom" };

        Params params = new Params(args);

        assertTrue(params.resetRom());
        assertEquals(1, params.getFiles().size());
        assertEquals("my.rom", params.getFiles().get(0).inputName());
        assertEquals("my.cas", params.getFiles().get(0).outputName());
        assertEquals(OutputMode.CAS, params.getFiles().get(0).outputMode());
        assertNull(params.getFiles().get(0).tapeSpeed());
    }

    @Test
    public void writeCasSingleFileCustomNameWithoutBps() {
        String[] args = { "convert", "-r", "-m", "-c", "out.cas", "my.rom" };

        Params params = new Params(args);

        assertTrue(params.resetRom());
        assertTrue(params.megaRam());
        assertEquals(1, params.getFiles().size());
        assertEquals("my.rom", params.getFiles().get(0).inputName());
        assertEquals("out.cas", params.getFiles().get(0).outputName());
        assertEquals(OutputMode.CAS, params.getFiles().get(0).outputMode());
    }

    @Test
    public void writeCasMultipleFilesWithoutBps() {
        String[] args = { "convert", "-r", "-c", "my.rom", "another.rom", "more.rom" };

        Params params = new Params(args);

        assertTrue(params.resetRom());
        assertEquals(3, params.getFiles().size());
        assertEquals("my.cas", params.getFiles().get(0).outputName());
        assertEquals("anothe.cas", params.getFiles().get(1).outputName());
        assertEquals("more.cas", params.getFiles().get(2).outputName());
    }

    @Test
    public void writeCasMultipleFilesIgnoresCustomOutputName() {
        String[] args = { "convert", "-c", "out.cas", "my.rom", "another.rom" };

        Params params = new Params(args);

        assertEquals(2, params.getFiles().size());
        assertEquals("my.cas", params.getFiles().get(0).outputName());
        assertEquals("anothe.cas", params.getFiles().get(1).outputName());
    }

    @Test
    public void writeCasSkipsCasInputsAndAcceptsTsxInputs() {
        Params casSkip = new Params(new String[] { "convert", "-c", "game.cas" });
        assertEquals(0, casSkip.getFiles().size());

        Params tsxToCas = new Params(new String[] { "convert", "-c", "game.tsx" });
        assertEquals(1, tsxToCas.getFiles().size());
        assertEquals(OutputMode.CAS, tsxToCas.getFiles().get(0).outputMode());
        assertEquals("game.cas", tsxToCas.getFiles().get(0).outputName());
        assertNull(tsxToCas.getFiles().get(0).tapeSpeed());
    }

    @Test
    public void writeTsxDefaultsTo2400BpsAndHandlesExplicitSpeedAndTsxReTiming() {
        Params defaultTsx = new Params(new String[] { "convert", "-r", "-t", "my.rom" });
        assertTrue(defaultTsx.resetRom());
        assertEquals(1, defaultTsx.getFiles().size());
        assertEquals(OutputMode.TSX, defaultTsx.getFiles().get(0).outputMode());
        assertEquals(TapeSpeed.BPS_2400, defaultTsx.getFiles().get(0).tapeSpeed());
        assertEquals("my.tsx", defaultTsx.getFiles().get(0).outputName());

        Params customTsx = new Params(new String[] { "convert", "-t", "out.tsx", "my.rom" });
        assertEquals(1, customTsx.getFiles().size());
        assertEquals("out.tsx", customTsx.getFiles().get(0).outputName());
        assertEquals(TapeSpeed.BPS_2400, customTsx.getFiles().get(0).tapeSpeed());

        Params turboTsx = new Params(new String[] { "convert", "-t", "--turbo", "my.rom" });
        assertEquals(1, turboTsx.getFiles().size());
        assertEquals(TapeSpeed.BPS_2400, turboTsx.getFiles().get(0).tapeSpeed());
        assertTrue(turboTsx.getFiles().get(0).turbo());
        assertEquals("my.tsx", turboTsx.getFiles().get(0).outputName());

        Params turboTsx1200 = new Params(new String[] { "convert", "-t", "--turbo", "-b", "1200", "my.rom" });
        assertEquals(1, turboTsx1200.getFiles().size());
        assertEquals(TapeSpeed.BPS_1200, turboTsx1200.getFiles().get(0).tapeSpeed());
        assertTrue(turboTsx1200.getFiles().get(0).turbo());
        assertEquals("my.tsx", turboTsx1200.getFiles().get(0).outputName());

        Params skipTsxNoBps = new Params(new String[] { "convert", "-t", "game.tsx" });
        assertEquals(0, skipTsxNoBps.getFiles().size());

        Params skipTsxImplicitDefault = new Params(new String[] { "convert", "game.tsx" });
        assertEquals(0, skipTsxImplicitDefault.getFiles().size());

        Params retimeTsx = new Params(new String[] { "convert", "-t", "-b", "1200", "game.tsx" });
        assertEquals(1, retimeTsx.getFiles().size());
        assertEquals(TapeSpeed.BPS_1200, retimeTsx.getFiles().get(0).tapeSpeed());
        assertEquals("game.tsx", retimeTsx.getFiles().get(0).outputName());

        Params retimeTsxImplicit = new Params(new String[] { "convert", "-b", "1200", "game.tsx" });
        assertEquals(1, retimeTsxImplicit.getFiles().size());
        assertEquals(OutputMode.TSX, retimeTsxImplicit.getFiles().get(0).outputMode());
        assertEquals(TapeSpeed.BPS_1200, retimeTsxImplicit.getFiles().get(0).tapeSpeed());

        Params combined = new Params(new String[] { "convert", "-t", "-w", "-b", "2400", "my.rom" });
        assertEquals(0, combined.getFiles().size());
    }

    @Test
    public void sampleRateOverrideAndTsxPlaybackWithoutBps() {
        Params customSr = new Params(new String[] { "convert", "-s", "48000", "-w", "-b", "2400", "my.rom" });
        assertEquals(1, customSr.getFiles().size());
        assertEquals(SampleRate.sr48000, customSr.getFiles().get(0).sampleRate());

        Params sr33075Short = new Params(new String[] { "convert", "-s", "33075", "--turbo", "-w", "my.rom" });
        assertEquals(1, sr33075Short.getFiles().size());
        assertEquals(SampleRate.sr33075, sr33075Short.getFiles().get(0).sampleRate());

        Params sr33075Long = new Params(new String[] { "play", "--sr", "33075", "-f", "my.rom" });
        assertEquals(1, sr33075Long.getFiles().size());
        assertEquals(SampleRate.sr33075, sr33075Long.getFiles().get(0).sampleRate());

        Params invalidSr = new Params(new String[] { "convert", "-s", "96000", "-w", "-b", "2400", "my.rom" });
        assertEquals(0, invalidSr.getFiles().size());

        Params tsxPlay = new Params(new String[] { "play", "game.tsx" });
        assertEquals(1, tsxPlay.getFiles().size());
        assertEquals(OutputMode.PLAY, tsxPlay.getFiles().get(0).outputMode());
        assertNull(tsxPlay.getFiles().get(0).tapeSpeed());
        assertEquals(SampleRate.sr44100, tsxPlay.getFiles().get(0).sampleRate());

        Params tsxWav = new Params(new String[] { "convert", "-i", "-s", "22050", "-w", "out.wav", "game.tsx" });
        assertEquals(1, tsxWav.getFiles().size());
        assertEquals(OutputMode.WAV, tsxWav.getFiles().get(0).outputMode());
        assertEquals("out.wav", tsxWav.getFiles().get(0).outputName());
        assertNull(tsxWav.getFiles().get(0).tapeSpeed());
        assertEquals(SampleRate.sr22050, tsxWav.getFiles().get(0).sampleRate());
        assertTrue(tsxWav.getFiles().get(0).inverted());
    }

    @Test
    public void turboFlagAndBpsValidation() {
        Params directPlay = new Params(new String[] { "play", "-i", "-m", "--turbo", "my.rom" });
        assertTrue(directPlay.turbo());
        assertTrue(directPlay.megaRam());
        assertEquals(1, directPlay.getFiles().size());
        assertEquals(TapeSpeed.BPS_2400, directPlay.getFiles().get(0).tapeSpeed());
        assertTrue(directPlay.getFiles().get(0).turbo());
        assertTrue(directPlay.getFiles().get(0).inverted());
        assertEquals(OutputMode.PLAY, directPlay.getFiles().get(0).outputMode());

        Params shortFastFlag = new Params(new String[] { "convert", "-f", "-w", "out.wav", "-b", "3000", "my.rom" });
        assertTrue(shortFastFlag.turbo());
        assertEquals(1, shortFastFlag.getFiles().size());
        assertEquals(OutputMode.WAV, shortFastFlag.getFiles().get(0).outputMode());
        assertEquals("out.wav", shortFastFlag.getFiles().get(0).outputName());
        assertEquals(TapeSpeed.BPS_3000, shortFastFlag.getFiles().get(0).tapeSpeed());
        assertTrue(shortFastFlag.getFiles().get(0).turbo());

        Params fastLoadFlag = new Params(new String[] { "convert", "--fast-load", "--wav", "my.rom" });
        assertTrue(fastLoadFlag.turbo());
        assertEquals(OutputMode.WAV, fastLoadFlag.getFiles().get(0).outputMode());
        assertEquals("my.wav", fastLoadFlag.getFiles().get(0).outputName());
        assertEquals(TapeSpeed.BPS_2400, fastLoadFlag.getFiles().get(0).tapeSpeed());
        assertTrue(fastLoadFlag.getFiles().get(0).turbo());

        Params at3000 = new Params(new String[] { "convert", "-w", "-b", "3000", "my.rom" });
        assertEquals(1, at3000.getFiles().size());
        assertEquals(TapeSpeed.BPS_3000, at3000.getFiles().get(0).tapeSpeed());
        assertFalse(at3000.getFiles().get(0).turbo());

        Params legacyPositionalTurbo = new Params(new String[] { "play", "turbo", "my.rom" });
        assertEquals(0, legacyPositionalTurbo.getFiles().size());

        Params legacyPositionalTurboWav = new Params(new String[] { "convert", "-w", "out.wav", "turbo", "my.rom" });
        assertEquals(0, legacyPositionalTurboWav.getFiles().size());

        Params at3600 = new Params(new String[] { "convert", "-w", "-b", "3600", "my.rom" });
        assertEquals(0, at3600.getFiles().size());

        Params casTurbo = new Params(new String[] { "convert", "-c", "--turbo", "my.rom" });
        assertEquals(0, casTurbo.getFiles().size());

        Params casFastShort = new Params(new String[] { "convert", "--cas", "-f", "my.rom" });
        assertEquals(0, casFastShort.getFiles().size());
    }

    @Test
    public void doubleDashAliasesWorkAcrossModesAndOrdering() {
        Params wavLongAll = new Params(new String[] {
                "convert", "--invert-waveform", "--reset", "--megarom", "ascii8",
                "--sr", "48000", "--bps", "1200", "--fast-load", "--wav", "out.wav", "my.rom"
        });
        assertTrue(wavLongAll.inverted());
        assertTrue(wavLongAll.resetRom());
        assertTrue(wavLongAll.megaRam());
        assertEquals(MapperType.ASCII8, wavLongAll.mapperType());
        assertTrue(wavLongAll.turbo());
        assertEquals(SampleRate.sr48000, wavLongAll.sampleRate());
        assertEquals(TapeSpeed.BPS_1200, wavLongAll.tapeSpeed());
        assertEquals(1, wavLongAll.getFiles().size());
        assertEquals(OutputMode.WAV, wavLongAll.getFiles().get(0).outputMode());
        assertEquals("out.wav", wavLongAll.getFiles().get(0).outputName());
        assertEquals("my.rom", wavLongAll.getFiles().get(0).inputName());

        Params tsxLongRetime = new Params(new String[] { "convert", "--tsx", "custom.tsx", "--bps", "1200", "game.tsx" });
        assertEquals(1, tsxLongRetime.getFiles().size());
        assertEquals(OutputMode.TSX, tsxLongRetime.getFiles().get(0).outputMode());
        assertEquals("custom.tsx", tsxLongRetime.getFiles().get(0).outputName());
        assertEquals(TapeSpeed.BPS_1200, tsxLongRetime.getFiles().get(0).tapeSpeed());

        Params casLong = new Params(new String[] { "convert", "--megarom", "--cas", "out.cas", "my.rom" });
        assertTrue(casLong.megaRam());
        assertEquals(MapperType.AUTO, casLong.mapperType());
        assertEquals(1, casLong.getFiles().size());
        assertEquals(OutputMode.CAS, casLong.getFiles().get(0).outputMode());
        assertEquals("out.cas", casLong.getFiles().get(0).outputName());
    }

    @Test
    public void profilesApplyDefaultsAndAllowAdvancedOverridesInAnyOrder() {
        Params compat = new Params(new String[] { "play", "-p", "compatible", "my.rom" });
        assertEquals(TapeProfile.COMPATIBLE, compat.profile());
        assertEquals(TapeSpeed.BPS_1200, compat.tapeSpeed());
        assertEquals(SampleRate.sr44100, compat.sampleRate());
        assertFalse(compat.turbo());
        assertEquals(1, compat.getFiles().size());

        Params def = new Params(new String[] { "play", "-p", "default", "my.rom" });
        assertEquals(TapeProfile.DEFAULT, def.profile());
        assertEquals(TapeSpeed.BPS_2400, def.tapeSpeed());
        assertEquals(SampleRate.sr44100, def.sampleRate());
        assertFalse(def.turbo());
        assertEquals(1, def.getFiles().size());

        Params fastest = new Params(new String[] { "play", "-p", "fastest", "my.rom" });
        assertEquals(TapeProfile.FASTEST, fastest.profile());
        assertEquals(TapeSpeed.BPS_2400, fastest.tapeSpeed());
        assertEquals(SampleRate.sr48000, fastest.sampleRate());
        assertTrue(fastest.turbo());
        assertEquals(1, fastest.getFiles().size());

        Params fastestUpper = new Params(new String[] { "play", "--profile", "FASTEST", "-m", "my.rom" });
        assertEquals(TapeProfile.FASTEST, fastestUpper.profile());
        assertEquals(TapeSpeed.BPS_2400, fastestUpper.tapeSpeed());
        assertEquals(SampleRate.sr48000, fastestUpper.sampleRate());
        assertTrue(fastestUpper.turbo());
        assertTrue(fastestUpper.megaRam());
        assertEquals(1, fastestUpper.getFiles().size());

        Params overrideAfter = new Params(new String[] { "play", "-p", "fastest", "-s", "33075", "my.rom" });
        assertEquals(TapeSpeed.BPS_2400, overrideAfter.tapeSpeed());
        assertEquals(SampleRate.sr33075, overrideAfter.sampleRate());
        assertTrue(overrideAfter.turbo());

        Params overrideBefore = new Params(new String[] { "play", "-s", "33075", "-p", "fastest", "my.rom" });
        assertEquals(TapeSpeed.BPS_2400, overrideBefore.tapeSpeed());
        assertEquals(SampleRate.sr33075, overrideBefore.sampleRate());
        assertTrue(overrideBefore.turbo());

        Params overrideBpsBefore = new Params(new String[] { "play", "-b", "1200", "-p", "fastest", "my.rom" });
        assertEquals(TapeSpeed.BPS_1200, overrideBpsBefore.tapeSpeed());
        assertEquals(SampleRate.sr48000, overrideBpsBefore.sampleRate());
        assertTrue(overrideBpsBefore.turbo());

        Params compatTurbo = new Params(new String[] { "play", "-p", "compatible", "-f", "my.rom" });
        assertEquals(TapeSpeed.BPS_1200, compatTurbo.tapeSpeed());
        assertEquals(SampleRate.sr44100, compatTurbo.sampleRate());
        assertTrue(compatTurbo.turbo());

        Params compatCas = new Params(new String[] { "convert", "-p", "compatible", "-c", "my.rom" });
        assertEquals(1, compatCas.getFiles().size());
        assertEquals(OutputMode.CAS, compatCas.getFiles().get(0).outputMode());
        assertNull(compatCas.getFiles().get(0).tapeSpeed());
        assertFalse(compatCas.getFiles().get(0).turbo());

        Params defaultCas = new Params(new String[] { "convert", "-c", "-p", "default", "my.rom" });
        assertEquals(1, defaultCas.getFiles().size());
        assertEquals(OutputMode.CAS, defaultCas.getFiles().get(0).outputMode());
        assertNull(defaultCas.getFiles().get(0).tapeSpeed());
        assertFalse(defaultCas.getFiles().get(0).turbo());

        Params fastestCas = new Params(new String[] { "convert", "-p", "fastest", "-c", "my.rom" });
        assertEquals(0, fastestCas.getFiles().size());

        Params invalidProfile = new Params(new String[] { "play", "-p", "unknown", "my.rom" });
        assertEquals(0, invalidProfile.getFiles().size());

        Params missingProfile = new Params(new String[] { "play", "-p", "my.rom" });
        assertEquals(0, missingProfile.getFiles().size());

        Params nativeTsx = new Params(new String[] { "play", "game.tsx" });
        assertEquals(1, nativeTsx.getFiles().size());
        assertNull(nativeTsx.getFiles().get(0).tapeSpeed());

        Params compatTsx = new Params(new String[] { "convert", "-t", "-p", "compatible", "game.tsx" });
        assertEquals(1, compatTsx.getFiles().size());
        assertEquals(OutputMode.TSX, compatTsx.getFiles().get(0).outputMode());
        assertEquals(TapeSpeed.BPS_1200, compatTsx.getFiles().get(0).tapeSpeed());
    }

    @Test
    public void rejectsMissingOrUnknownSubcommandAndCrossSubcommandFlags() {
        Params legacyFileOnly = new Params(new String[] { "my.rom" });
        assertNull(legacyFileOnly.subcommand());
        assertEquals(0, legacyFileOnly.getFiles().size());

        Params legacyWavFlag = new Params(new String[] { "-w", "my.rom" });
        assertNull(legacyWavFlag.subcommand());
        assertEquals(0, legacyWavFlag.getFiles().size());

        Params unknownCommand = new Params(new String[] { "foo", "my.rom" });
        assertNull(unknownCommand.subcommand());
        assertEquals(0, unknownCommand.getFiles().size());

        assertEquals(0, new Params(new String[] { "play", "-w", "my.rom" }).getFiles().size());
        assertEquals(0, new Params(new String[] { "play", "-t", "my.rom" }).getFiles().size());
        assertEquals(0, new Params(new String[] { "play", "-c", "my.rom" }).getFiles().size());
        assertEquals(0, new Params(new String[] { "play", "--list-devices", "my.rom" }).getFiles().size());
        assertEquals(0, new Params(new String[] { "convert", "--list-devices", "my.rom" }).getFiles().size());
        assertEquals(0, new Params(new String[] { "convert", "--silence-timeout", "5", "my.rom" }).getFiles().size());
    }

    @Test
    public void globalAndSubcommandHelpAreProperlyScoped() {
        for (String[] helpArgs : new String[][] { {}, { "-h" }, { "--help" }, { "help" } }) {
            String global = captureStdout(() -> new Params(helpArgs));
            assertTrue(global.contains("Usage: msx2cas <command> [options]"));
            assertTrue(global.contains("play"));
            assertTrue(global.contains("convert"));
            assertTrue(global.contains("record"));
            assertFalse(global.contains("--megarom"));
            assertFalse(global.contains("--silence-timeout"));
        }

        for (String[] playHelpArgs : new String[][] { { "play", "-h" }, { "play", "--help" }, { "help", "play" } }) {
            String playUsage = captureStdout(() -> new Params(playHelpArgs));
            assertTrue(playUsage.contains("Usage: msx2cas play [options] <input-file>"));
            assertTrue(playUsage.contains("-p, --profile <name>"));
            assertTrue(playUsage.contains("-m, --megarom"));
            assertTrue(playUsage.contains("Playback controls:"));
            assertFalse(playUsage.contains("-w, --wav"));
            assertFalse(playUsage.contains("-c, --cas"));
            assertFalse(playUsage.contains("-t, --tsx"));
            assertFalse(playUsage.contains("--list-devices"));
        }

        for (String[] convertHelpArgs : new String[][] {
                { "convert", "-h" }, { "convert", "--help" }, { "help", "convert" }
        }) {
            String convertUsage = captureStdout(() -> new Params(convertHelpArgs));
            assertTrue(convertUsage.contains("Usage: msx2cas convert [options] <input-file>"));
            assertTrue(convertUsage.contains("-t, --tsx [<output-file>]"));
            assertTrue(convertUsage.contains("-w, --wav [<output-file>]"));
            assertTrue(convertUsage.contains("-c, --cas [<output-file>]"));
            assertTrue(convertUsage.contains("-p, --profile <name>"));
            assertTrue(convertUsage.contains("-f, --turbo, --fast-load"));
            assertFalse(convertUsage.contains("Playback controls:"));
            assertFalse(convertUsage.contains("--list-devices"));
        }
    }
}
