/*
 * Copyright 2026 retouching
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package party.maigo.visiondisplay.cli;

import java.io.PrintStream;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;
import party.maigo.visiondisplay.cli.command.CommandExecutor;
import party.maigo.visiondisplay.cli.ffmpeg.FfmpegLocator;
import party.maigo.visiondisplay.cli.ffmpeg.FfmpegSession;
import party.maigo.visiondisplay.core.schedule.Ticker;

/** Entry point and composition root for the Vision Display command-line tool (L11). */
public final class VisionDisplayCli {
    private static final Duration DEFAULT_FRAME_READ_TIMEOUT = Duration.ofSeconds(30);

    private VisionDisplayCli() {}

    /**
     * Runs the Vision Display CLI and terminates the JVM with a non-zero exit status on failure.
     *
     * @param args command-line arguments
     */
    public static void main(String[] args) {
        int exitCode = run(args, System.out, System.err);
        if (exitCode != 0) {
            System.exit(exitCode);
        }
    }

    static int run(String[] args, PrintStream out, PrintStream err) {
        return run(args, out, err, System::nanoTime, FfmpegSession::startProcess, FfmpegLocator::locate);
    }

    static int run(
            String[] args,
            PrintStream out,
            PrintStream err,
            Ticker ticker,
            Function<List<String>, Process> processStarter,
            Function<@Nullable Path, Path> ffmpegLocator) {
        return CommandExecutor.dispatch(
                args, out, err, ticker, processStarter, ffmpegLocator, DEFAULT_FRAME_READ_TIMEOUT);
    }
}
