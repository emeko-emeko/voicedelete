package dev.voicedelete;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ModelsTest {
	@TempDir
	Path dir;

	@Test
	void unzipDropsTheTopFolder() throws IOException {
		Models.unzip(zip("vosk-model/am/final.mdl"), dir.resolve("ru"));
		assertEquals("x", Files.readString(dir.resolve("ru/am/final.mdl")));
	}

	@Test
	void unzipRefusesPathsOutsideTheFolder() {
		assertThrows(IOException.class, () -> Models.unzip(zip("vosk-model/../../evil"), dir.resolve("ru")));
		assertFalse(Files.exists(dir.resolve("evil")));
	}

	private static InputStream zip(String name) throws IOException {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (ZipOutputStream out = new ZipOutputStream(bytes)) {
			out.putNextEntry(new ZipEntry(name));
			out.write('x');
		}
		return new ByteArrayInputStream(bytes.toByteArray());
	}
}
