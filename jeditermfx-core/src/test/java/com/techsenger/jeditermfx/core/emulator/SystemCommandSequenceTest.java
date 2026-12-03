package com.techsenger.jeditermfx.core.emulator;

import com.techsenger.jeditermfx.core.ArrayTerminalDataStream;
import com.techsenger.jeditermfx.core.TerminalDataStream;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;
import java.util.stream.IntStream;

import static com.techsenger.jeditermfx.core.util.Ascii.BEL_CHAR;
import static com.techsenger.jeditermfx.core.util.Ascii.ESC_CHAR;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Checks parsing and formatting of operating system command sequences. */
class SystemCommandSequenceTest {

    /** The seven-bit form of the string terminator, ESC followed by a backslash. */
    private static final String TWO_BYTES_TERMINATOR = ESC_CHAR + "\\";

    /** Creates the parser test fixture. */
    SystemCommandSequenceTest() {
    }

    /**
     * Parses a sequence terminated by BEL.
     *
     * @throws IOException if a terminated sequence cannot be read
     */
    @Test
    void parsesBellTerminator() throws IOException {
        assertArgs("foo" + BEL_CHAR, List.of("foo"));
    }

    /**
     * Parses both forms of the string terminator.
     *
     * @throws IOException if a terminated sequence cannot be read
     */
    @Test
    void parsesSevenAndEightBitStringTerminators() throws IOException {
        assertArgs("bar" + TWO_BYTES_TERMINATOR, List.of("bar"));
        assertArgs("bar\u009c", List.of("bar"));
    }

    /**
     * Preserves empty leading and trailing arguments in the parsed sequence.
     *
     * @throws IOException if a terminated sequence cannot be read
     */
    @Test
    void preservesEmptyArguments() throws IOException {
        assertArgs("0;My title" + BEL_CHAR, List.of("0", "My title"));
        assertArgs("0;My title;" + BEL_CHAR, List.of("0", "My title", ""));
        assertArgs(";0;My title;" + BEL_CHAR, List.of("", "0", "My title", ""));
    }

    /**
     * Replies using the same terminator as the request.
     *
     * @throws IOException if a terminated sequence cannot be read
     */
    @Test
    void formatUsingSameTerminator() throws IOException {
        var bellRequest = parse("2;Test 1" + BEL_CHAR);
        assertEquals(ESC_CHAR + "]foo" + BEL_CHAR, bellRequest.format(List.of("foo")));
        var stRequest = parse("2;Test 2" + TWO_BYTES_TERMINATOR);
        assertEquals(ESC_CHAR + "]bar;baz" + TWO_BYTES_TERMINATOR, stRequest.format(List.of("bar", "baz")));
    }

    /**
     * Retains the full list and order of arguments in a long sequence.
     *
     * @throws IOException if the long sequence cannot be read
     */
    @Test
    void preservesManyArgumentsInOrder() throws IOException {
        var arguments = IntStream.range(0, 1000).mapToObj(index -> "argument " + index).toList();
        assertArgs(String.join(";", arguments) + BEL_CHAR, arguments);
    }

    /** Reports end of input when the sequence contains no terminator. */
    @Test
    void rejectsUnterminatedSequence() {
        assertThrows(TerminalDataStream.EOF.class, () -> parse("0;truncated"));
    }

    /**
     * Parses the sequence body after the OSC introducer.
     *
     * @param text the arguments and terminator to parse
     * @return the decoded command
     * @throws IOException if the stream ends before a terminator
     */
    private static SystemCommandSequence parse(String text) throws IOException {
        return new SystemCommandSequence(new ArrayTerminalDataStream(text.toCharArray()));
    }

    /**
     * Compares a decoded command's arguments to the expected sequence.
     *
     * @param text the encoded arguments and terminator
     * @param expectedArgs the expected arguments
     * @throws IOException if the stream ends before a terminator
     */
    private static void assertArgs(String text, List<String> expectedArgs) throws IOException {
        assertEquals(expectedArgs, parse(text).getArgs());
    }
}
