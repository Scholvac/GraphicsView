package de.sos.gvc.web.engine.chromium;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class WindowsSocketPathFixTest {

	@Test
	void detectsNonAsciiCharacters() {
		assertTrue(WindowsSocketPathFix.isAscii("C:\\Users\\Public"));
		assertFalse(WindowsSocketPathFix.isAscii("C:\\Users\\S\u00f6ren"));
	}

	@Test
	void skipsDirectoriesThatCannotBeUsed(@TempDir final Path dir) throws Exception {
		final Path umlaut = Files.createDirectory(dir.resolve("\u00f6"));
		final Path ascii = Files.createDirectory(dir.resolve("ascii"));
		// the temporary directory of the test itself may contain non ASCII characters
		final String expected = WindowsSocketPathFix.isAscii(ascii.toString()) ? ascii.toString() : null;

		assertEquals(expected,
				WindowsSocketPathFix.firstUsable(null, umlaut.toString(), dir.resolve("missing").toString(), ascii.toString()));
		assertNull(WindowsSocketPathFix.firstUsable((String) null));
	}
}
