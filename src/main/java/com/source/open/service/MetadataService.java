package com.source.open.service;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.ByteArrayInputStream;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import javax.xml.parsers.DocumentBuilderFactory;

import org.openpdf.text.exceptions.BadPasswordException;
import org.openpdf.text.pdf.PdfDate;
import org.openpdf.text.pdf.PdfReader;
import org.openpdf.text.pdf.RandomAccessFileOrArray;
import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;
import org.springframework.stereotype.Service;
import org.w3c.dom.Document;
import org.w3c.dom.NodeList;

import com.drew.imaging.ImageMetadataReader;
import com.drew.lang.GeoLocation;
import com.drew.metadata.Directory;
import com.drew.metadata.Metadata;
import com.drew.metadata.Tag;
import com.drew.metadata.exif.ExifIFD0Directory;
import com.drew.metadata.exif.ExifSubIFDDirectory;
import com.drew.metadata.exif.GpsDirectory;
import com.drew.metadata.file.FileTypeDirectory;
import com.source.open.util.ByteSizeFormatter;

import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Builds the "Info" panel for a file or folder: ordered sections of
 * label -> value pairs ("File", "Image", "Camera", "Audio", "Document", ...).
 * Basic info is always present; each type-specific extractor is isolated so a
 * file that fails to parse still gets its basic info plus a one-line note.
 */
@Log4j2
@RequiredArgsConstructor
@Service
public class MetadataService {

	private static final int FOLDER_WALK_LIMIT = 10_000;
	private static final long TEXT_SCAN_CHAR_LIMIT = 50_000_000L;
	private static final int ZIP_LIST_LIMIT = 20;
	private static final int OFFICE_XML_MAX_BYTES = 1024 * 1024;
	private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter
			.ofPattern("yyyy-MM-dd HH:mm:ss z", Locale.ROOT).withZone(ZoneId.systemDefault());

	private static final Set<String> TEXT_EXTENSIONS = Set.of("txt", "md", "log", "csv", "tsv", "json", "xml", "yml",
			"yaml", "ini", "conf", "cfg", "properties", "toml", "java", "js", "ts", "jsx", "tsx", "py", "c", "cpp", "h",
			"hpp", "cs", "go", "rs", "kt", "rb", "php", "sh", "bat", "ps1", "css", "scss", "html", "htm", "sql",
			"gitignore", "env", "srt", "vtt", "svg");
	private static final Set<String> OFFICE_EXTENSIONS = Set.of("docx", "xlsx", "pptx");

	private record Signature(int offset, byte[] magic, String label, Set<String> extensions) {
		Signature(int offset, String magic, String label, String... extensions) {
			this(offset, magic.getBytes(StandardCharsets.ISO_8859_1), label, Set.of(extensions));
		}
	}

	// Checked in order - first match wins. Magic strings are ISO-8859-1 so "\u0089" etc. map to single bytes.
	private static final List<Signature> SIGNATURES = List.of(
			new Signature(0, "\u0089PNG\r\n\u001a\n", "PNG image", "png"),
			new Signature(0, "ÿØÿ", "JPEG image", "jpg", "jpeg", "jfif"),
			new Signature(0, "GIF8", "GIF image", "gif"),
			new Signature(8, "WEBP", "WebP image", "webp"),
			new Signature(8, "WAVE", "WAV audio", "wav"),
			new Signature(8, "AVI ", "AVI video", "avi"),
			new Signature(0, "\u0000\u0000\u0001\u0000", "ICO icon", "ico"),
			new Signature(0, "%PDF", "PDF document", "pdf"),
			new Signature(0, "PK\u0003\u0004", "ZIP-based archive (zip/docx/xlsx/pptx/jar/apk/epub)", "zip", "docx",
					"xlsx", "pptx", "jar", "war", "apk", "aab", "epub", "odt", "ods", "odp", "xpi", "vsix"),
			new Signature(0, "PK\u0005\u0006", "ZIP archive (empty)", "zip"),
			new Signature(0, "\u001f\u008b", "GZIP archive", "gz", "tgz"),
			new Signature(0, "7z¼¯'\u001c", "7-Zip archive", "7z"),
			new Signature(0, "Rar!\u001a\u0007", "RAR archive", "rar"),
			new Signature(0, "ID3", "MP3 audio (ID3 tagged)", "mp3"),
			new Signature(0, "fLaC", "FLAC audio", "flac"),
			new Signature(0, "OggS", "Ogg media", "ogg", "oga", "ogv", "opus"),
			new Signature(4, "ftyp", "ISO media (mp4/mov/m4a/heic)", "mp4", "m4a", "m4v", "mov", "heic", "heif",
					"avif", "3gp"),
			new Signature(0, "\u001aEß£", "Matroska/WebM media", "mkv", "webm", "mka"),
			new Signature(0, "ÐÏ\u0011à¡±\u001aá", "Legacy MS Office / OLE file", "doc",
					"xls", "ppt", "msi", "msg"),
			new Signature(0, "SQLite format 3\u0000", "SQLite database", "db", "sqlite", "sqlite3"),
			new Signature(0, "MZ", "Windows executable", "exe", "dll", "sys", "scr"),
			new Signature(0, "\u007fELF", "Linux/Unix executable (ELF)", "so", "o", "elf", "bin", ""),
			new Signature(0, "Êþº¾", "Java class file", "class"),
			new Signature(0, "wOF2", "WOFF2 font", "woff2"),
			new Signature(0, "wOFF", "WOFF font", "woff"),
			new Signature(0, "OTTO", "OpenType font", "otf"),
			new Signature(0, "\u0000\u0001\u0000\u0000", "TrueType font", "ttf"),
			new Signature(0, "BM", "BMP image", "bmp"));

	@FunctionalInterface
	private interface Extractor {
		void extract() throws Exception;
	}

	private final JsonMapper jsonMapper;

	// path|size|mtime -> checksums; only recomputed when the file changes.
	private final Map<String, Map<String, String>> checksumCache = new ConcurrentHashMap<>();

	public Map<String, Map<String, String>> describe(Path path, boolean withChecksums) throws IOException {
		Map<String, Map<String, String>> sections = new LinkedHashMap<>();
		BasicFileAttributes attrs = Files.readAttributes(path, BasicFileAttributes.class);
		String name = path.getFileName().toString();
		String ext = name.contains(".") ? name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT) : "";

		Map<String, String> file = new LinkedHashMap<>();
		sections.put("File", file);
		file.put("Name", name);

		if (attrs.isDirectory()) {
			file.put("Type", "Folder");
			putTimes(file, attrs);
			extractSafely(sections, "Folder", () -> sections.put("Folder", folderInfo(path)));
			return sections;
		}

		MediaType mime = MediaTypeFactory.getMediaType(name).orElse(null);
		byte[] header;
		try (InputStream in = Files.newInputStream(path)) {
			header = in.readNBytes(16);
		}
		Signature detected = detect(header);

		file.put("Type", mime != null ? mime.toString() : "Unknown");
		file.put("Extension", ext.isEmpty() ? "(none)" : "." + ext);
		file.put("Size", ByteSizeFormatter.format(attrs.size()) + String.format(Locale.ROOT, " (%,d bytes)", attrs.size()));
		putTimes(file, attrs);
		file.put("Read-only", Files.isWritable(path) ? "No" : "Yes");
		file.put("Hidden", Files.isHidden(path) ? "Yes" : "No");
		if (detected != null) {
			String note = detected.extensions().contains(ext) ? ""
					: ext.isEmpty() ? " - file has no extension" : " - doesn't match the ." + ext + " extension";
			file.put("Detected type", detected.label() + note);
		} else if (attrs.size() > 0) {
			file.put("Detected type", "No known signature");
		}

		String type = mime != null ? mime.getType() : "";
		if ("image".equals(type) && !"svg".equals(ext)) { // SVG is XML text, handled below
			extractSafely(sections, "Image", () -> imageInfo(path, sections));
		} else if ("video".equals(type) || "audio".equals(type)) {
			extractSafely(sections, "video".equals(type) ? "Video" : "Audio",
					() -> mediaInfo(path, "video".equals(type), sections));
		} else if ("pdf".equals(ext)) {
			extractSafely(sections, "PDF", () -> sections.put("PDF", pdfInfo(path)));
		}

		if (OFFICE_EXTENSIONS.contains(ext))
			extractSafely(sections, "Document", () -> sections.put("Document", officeInfo(path, ext)));
		if (detected != null && detected.label().startsWith("ZIP-based"))
			extractSafely(sections, "Archive", () -> sections.put("Archive", zipInfo(path)));
		if (TEXT_EXTENSIONS.contains(ext) || "text".equals(type) || (detected == null && looksLikeText(path)))
			extractSafely(sections, "Text", () -> sections.put("Text", textInfo(path, header)));

		if (withChecksums)
			extractSafely(sections, "Checksums", () -> sections.put("Checksums", checksums(path, attrs)));
		return sections;
	}

	private void extractSafely(Map<String, Map<String, String>> sections, String title, Extractor extractor) {
		try {
			extractor.extract();
		} catch (BadPasswordException e) {
			sections.put(title, Map.of("Encrypted", "Yes - password required to read details"));
		} catch (Exception | StackOverflowError | LinkageError e) {
			// Parsers see arbitrary user files - a malformed one must never fail the whole panel.
			// LinkageError: OpenPDF needs the optional BouncyCastle jars for some encrypted PDFs.
			log.debug("Could not extract {} metadata", title, e);
			sections.put(title, Map.of("Details", "Unavailable - " + (e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName())));
		}
	}

	private static void putTimes(Map<String, String> section, BasicFileAttributes attrs) {
		section.put("Created", formatTime(attrs.creationTime()));
		section.put("Modified", formatTime(attrs.lastModifiedTime()));
		section.put("Accessed", formatTime(attrs.lastAccessTime()));
	}

	private static String formatTime(FileTime time) {
		return DATE_FORMAT.format(time.toInstant());
	}

	private static void putIfPresent(Map<String, String> section, String label, Object value) {
		if (value != null && !value.toString().isBlank())
			section.put(label, value.toString().strip());
	}

	// ---------------------------------------------------------------- detection

	static Signature detect(byte[] header) {
		for (Signature s : SIGNATURES) {
			if (header.length < s.offset() + s.magic().length)
				continue;
			boolean match = true;
			for (int i = 0; i < s.magic().length && match; i++)
				match = header[s.offset() + i] == s.magic()[i];
			if (match)
				return s;
		}
		return null;
	}

	private static boolean looksLikeText(Path path) throws IOException {
		byte[] sample;
		try (InputStream in = Files.newInputStream(path)) {
			sample = in.readNBytes(8192);
		}
		if (sample.length == 0)
			return false;
		for (byte b : sample)
			if (b == 0)
				return false;
		return true;
	}

	// ------------------------------------------------------------------ folder

	private static Map<String, String> folderInfo(Path dir) throws IOException {
		long[] counts = new long[3]; // files, folders, bytes
		boolean[] truncated = { false };
		Files.walkFileTree(dir, new SimpleFileVisitor<>() {
			@Override
			public FileVisitResult preVisitDirectory(Path d, BasicFileAttributes a) {
				if (!d.equals(dir))
					counts[1]++;
				return limitReached() ? FileVisitResult.TERMINATE : FileVisitResult.CONTINUE;
			}

			@Override
			public FileVisitResult visitFile(Path f, BasicFileAttributes a) {
				counts[0]++;
				counts[2] += a.size();
				return limitReached() ? FileVisitResult.TERMINATE : FileVisitResult.CONTINUE;
			}

			@Override
			public FileVisitResult visitFileFailed(Path f, IOException e) {
				return FileVisitResult.CONTINUE;
			}

			private boolean limitReached() {
				truncated[0] = counts[0] + counts[1] >= FOLDER_WALK_LIMIT;
				return truncated[0];
			}
		});
		String plus = truncated[0] ? "+" : "";
		Map<String, String> section = new LinkedHashMap<>();
		section.put("Files", String.format(Locale.ROOT, "%,d%s", counts[0], plus));
		section.put("Subfolders", String.format(Locale.ROOT, "%,d%s", counts[1], plus));
		section.put("Total size", ByteSizeFormatter.format(counts[2]) + plus
				+ String.format(Locale.ROOT, " (%,d bytes%s)", counts[2], plus));
		if (truncated[0])
			section.put("Note", "Stopped counting after " + String.format(Locale.ROOT, "%,d", FOLDER_WALK_LIMIT) + " items");
		return section;
	}

	// ------------------------------------------------------------------- image

	private static void imageInfo(Path path, Map<String, Map<String, String>> sections) throws Exception {
		Metadata md = ImageMetadataReader.readMetadata(path.toFile());
		Map<String, String> image = new LinkedHashMap<>();

		Integer width = null, height = null;
		for (Directory d : md.getDirectories()) {
			if (d.getName().contains("Thumbnail"))
				continue;
			Integer w = null, h = null;
			for (Tag t : d.getTags()) {
				if (t.getTagName().equals("Image Width"))
					w = d.getInteger(t.getTagType());
				else if (t.getTagName().equals("Image Height"))
					h = d.getInteger(t.getTagType());
			}
			if (w != null && h != null) {
				width = w;
				height = h;
				break;
			}
		}
		if (width != null)
			image.put("Dimensions", String.format(Locale.ROOT, "%d × %d (%.1f MP)", width, height, width * (double) height / 1_000_000));

		FileTypeDirectory fileType = md.getFirstDirectoryOfType(FileTypeDirectory.class);
		if (fileType != null)
			putIfPresent(image, "Format", fileType.getDescription(FileTypeDirectory.TAG_DETECTED_FILE_TYPE_LONG_NAME));
		for (Directory d : md.getDirectories())
			for (Tag t : d.getTags())
				if (!image.containsKey("Bit depth") && Set.of("Bits Per Sample", "Data Precision", "Bits Per Pixel").contains(t.getTagName()))
					putIfPresent(image, "Bit depth", t.getDescription());
		sections.put("Image", image);

		ExifIFD0Directory ifd0 = md.getFirstDirectoryOfType(ExifIFD0Directory.class);
		ExifSubIFDDirectory sub = md.getFirstDirectoryOfType(ExifSubIFDDirectory.class);
		Map<String, String> camera = new LinkedHashMap<>();
		if (ifd0 != null) {
			putIfPresent(camera, "Make", ifd0.getDescription(ExifIFD0Directory.TAG_MAKE));
			putIfPresent(camera, "Model", ifd0.getDescription(ExifIFD0Directory.TAG_MODEL));
		}
		if (sub != null) {
			putIfPresent(camera, "Lens", sub.getDescription(ExifSubIFDDirectory.TAG_LENS_MODEL));
			String taken = sub.getDescription(ExifSubIFDDirectory.TAG_DATETIME_ORIGINAL);
			// EXIF writes "2026:07:15 18:42:10" - show the date part with dashes like other dates.
			putIfPresent(camera, "Date taken", taken == null ? null : taken.replaceFirst("^(\\d{4}):(\\d{2}):(\\d{2})", "$1-$2-$3"));
			putIfPresent(camera, "Exposure", sub.getDescription(ExifSubIFDDirectory.TAG_EXPOSURE_TIME));
			putIfPresent(camera, "Aperture", sub.getDescription(ExifSubIFDDirectory.TAG_FNUMBER));
			putIfPresent(camera, "ISO", sub.getDescription(ExifSubIFDDirectory.TAG_ISO_EQUIVALENT));
			putIfPresent(camera, "Focal length", sub.getDescription(ExifSubIFDDirectory.TAG_FOCAL_LENGTH));
			putIfPresent(camera, "Flash", sub.getDescription(ExifSubIFDDirectory.TAG_FLASH));
		}
		if (ifd0 != null) {
			putIfPresent(camera, "Orientation", ifd0.getDescription(ExifIFD0Directory.TAG_ORIENTATION));
			putIfPresent(camera, "Software", ifd0.getDescription(ExifIFD0Directory.TAG_SOFTWARE));
			putIfPresent(camera, "Artist", ifd0.getDescription(ExifIFD0Directory.TAG_ARTIST));
			putIfPresent(camera, "Copyright", ifd0.getDescription(ExifIFD0Directory.TAG_COPYRIGHT));
		}
		if (!camera.isEmpty())
			sections.put("Camera", camera);

		GpsDirectory gps = md.getFirstDirectoryOfType(GpsDirectory.class);
		GeoLocation location = gps != null ? gps.getGeoLocation() : null;
		if (location != null && !location.isZero()) {
			Map<String, String> loc = new LinkedHashMap<>();
			loc.put("Coordinates", String.format(Locale.ROOT, "%.6f, %.6f", location.getLatitude(), location.getLongitude()));
			putIfPresent(loc, "Altitude", gps.getDescription(GpsDirectory.TAG_ALTITUDE));
			sections.put("Location", loc);
		}
	}

	// ------------------------------------------------------------ audio/video

	private void mediaInfo(Path path, boolean isVideo, Map<String, Map<String, String>> sections) throws Exception {
		JsonNode probe = ffprobe(path);
		JsonNode format = probe.path("format");
		Map<String, String> media = new LinkedHashMap<>();

		putIfPresent(media, "Container", format.path("format_long_name").asString(null));
		double duration = format.path("duration").asDouble(-1);
		if (duration >= 0)
			media.put("Duration", formatDuration(duration));
		long bitRate = format.path("bit_rate").asLong(0);
		if (bitRate > 0)
			media.put("Overall bitrate", String.format(Locale.ROOT, "%,d kb/s", bitRate / 1000));

		int audioTracks = 0, subtitleTracks = 0;
		boolean videoDone = false, audioDone = false;
		for (JsonNode stream : probe.path("streams")) {
			String codecType = stream.path("codec_type").asString("");
			boolean attachedPic = stream.path("disposition").path("attached_pic").asInt(0) == 1;
			if ("video".equals(codecType) && attachedPic) {
				media.put("Album art", "Yes (" + stream.path("width").asInt() + " × " + stream.path("height").asInt() + ")");
			} else if ("video".equals(codecType) && !videoDone) {
				videoDone = true;
				media.put("Resolution", stream.path("width").asInt() + " × " + stream.path("height").asInt());
				putIfPresent(media, "Frame rate", formatFrameRate(stream.path("avg_frame_rate").asString("")));
				putIfPresent(media, "Video codec", stream.path("codec_long_name").asString(stream.path("codec_name").asString(null)));
				putIfPresent(media, "Pixel format", stream.path("pix_fmt").asString(null));
				String rotation = stream.path("tags").path("rotate").asString(null);
				for (JsonNode side : stream.path("side_data_list"))
					if (side.has("rotation"))
						rotation = side.path("rotation").asString();
				if (rotation != null && !"0".equals(rotation))
					media.put("Rotation", rotation + "°");
			} else if ("audio".equals(codecType)) {
				audioTracks++;
				if (!audioDone) {
					audioDone = true;
					putIfPresent(media, "Audio codec", stream.path("codec_long_name").asString(stream.path("codec_name").asString(null)));
					int sampleRate = stream.path("sample_rate").asInt(0);
					if (sampleRate > 0)
						media.put("Sample rate", String.format(Locale.ROOT, "%,d Hz", sampleRate));
					int channels = stream.path("channels").asInt(0);
					if (channels > 0) {
						String layout = stream.path("channel_layout").asString("");
						media.put("Channels", channels + (layout.isEmpty() ? "" : " (" + layout + ")"));
					}
					long audioBitRate = stream.path("bit_rate").asLong(0);
					if (audioBitRate > 0)
						media.put("Audio bitrate", String.format(Locale.ROOT, "%,d kb/s", audioBitRate / 1000));
				}
			} else if ("subtitle".equals(codecType)) {
				subtitleTracks++;
			}
		}
		if (isVideo) {
			media.put("Audio tracks", String.valueOf(audioTracks));
			if (subtitleTracks > 0)
				media.put("Subtitle tracks", String.valueOf(subtitleTracks));
		}
		sections.put(isVideo ? "Video" : "Audio", media);

		// Container tags (title/artist/album/encoder/creation_time ...) as-is - names vary by format.
		Map<String, String> tags = new LinkedHashMap<>();
		for (var entry : format.path("tags").properties()) {
			String value = entry.getValue().asString("");
			if (value.length() > 500)
				value = value.substring(0, 500) + "…";
			putIfPresent(tags, prettyKey(entry.getKey()), value);
		}
		if (!tags.isEmpty())
			sections.put("Tags", tags);
	}

	private JsonNode ffprobe(Path path) throws IOException, InterruptedException {
		// stdout goes to a temp file, not a pipe: a large JSON (many chapters/streams)
		// would otherwise fill the pipe buffer and deadlock before waitFor's timeout.
		Path out = Files.createTempFile("ffprobe-", ".json");
		try {
			Process process = new ProcessBuilder("ffprobe", "-v", "error", "-print_format", "json", "-show_format",
					"-show_streams", path.toString())
					.redirectOutput(out.toFile())
					.redirectError(ProcessBuilder.Redirect.DISCARD)
					.start();
			if (!process.waitFor(10, TimeUnit.SECONDS)) {
				process.destroyForcibly();
				throw new IOException("ffprobe timed out");
			}
			if (process.exitValue() != 0)
				throw new IOException("ffprobe could not read this file");
			return jsonMapper.readTree(out.toFile());
		} catch (IOException e) {
			if (e.getMessage() != null && e.getMessage().contains("Cannot run program"))
				throw new IOException("ffprobe (part of ffmpeg) is not installed on this node");
			throw e;
		} finally {
			Files.deleteIfExists(out);
		}
	}

	private static String formatDuration(double seconds) {
		long total = Math.round(seconds);
		return total >= 3600
				? String.format(Locale.ROOT, "%d:%02d:%02d", total / 3600, total % 3600 / 60, total % 60)
				: String.format(Locale.ROOT, "%d:%02d", total / 60, total % 60);
	}

	private static String formatFrameRate(String rate) {
		String[] parts = rate.split("/");
		try {
			double fps = parts.length == 2 ? Double.parseDouble(parts[0]) / Double.parseDouble(parts[1]) : Double.parseDouble(rate);
			return Double.isFinite(fps) && fps > 0 ? String.format(Locale.ROOT, "%.3f fps", fps).replaceAll("\\.?0+ fps$", " fps") : null;
		} catch (NumberFormatException e) {
			return null;
		}
	}

	private static String prettyKey(String key) {
		String spaced = key.replace('_', ' ').strip();
		return spaced.isEmpty() ? key : Character.toUpperCase(spaced.charAt(0)) + spaced.substring(1);
	}

	// --------------------------------------------------------------------- pdf

	private static Map<String, String> pdfInfo(Path path) throws IOException {
		// Partial (lazy) mode: plain RandomAccessFile, objects read on demand - the
		// PdfReader(String) constructor would parse the whole document up front.
		PdfReader reader;
		try {
			reader = new PdfReader(new RandomAccessFileOrArray(path.toString(), false, true), null);
		} catch (NoClassDefFoundError e) {
			// OpenPDF decrypts via the optional BouncyCastle jars (not bundled - ~8 MB),
			// and its info dict is encrypted too, so only the fact of encryption is known.
			// shortcut: add bcprov/bcpkix to pom.xml if details of encrypted PDFs are wanted.
			return Map.of("Encrypted", "Yes - details not readable");
		}
		try {
			Map<String, String> pdf = new LinkedHashMap<>();
			pdf.put("Pages", String.valueOf(reader.getNumberOfPages()));
			putIfPresent(pdf, "PDF version", reader.getPdfVersion());
			Map<String, String> info = reader.getInfo();
			putIfPresent(pdf, "Title", info.get("Title"));
			putIfPresent(pdf, "Author", info.get("Author"));
			putIfPresent(pdf, "Subject", info.get("Subject"));
			putIfPresent(pdf, "Keywords", info.get("Keywords"));
			putIfPresent(pdf, "Created with", info.get("Creator"));
			putIfPresent(pdf, "PDF producer", info.get("Producer"));
			putIfPresent(pdf, "Created", pdfDate(info.get("CreationDate")));
			putIfPresent(pdf, "Modified", pdfDate(info.get("ModDate")));
			pdf.put("Encrypted", reader.isEncrypted() ? "Yes" : "No");
			return pdf;
		} finally {
			reader.close();
		}
	}

	private static String pdfDate(String raw) {
		if (raw == null)
			return null;
		try {
			return DATE_FORMAT.format(PdfDate.decode(raw).toInstant());
		} catch (RuntimeException e) {
			return raw; // non-standard date string - show it verbatim
		}
	}

	// ------------------------------------------------------------ office (OOXML)

	private static Map<String, String> officeInfo(Path path, String ext) throws Exception {
		Map<String, String> doc = new LinkedHashMap<>();
		try (ZipFile zip = new ZipFile(path.toFile())) {
			Document core = readZipXml(zip, "docProps/core.xml");
			Document app = readZipXml(zip, "docProps/app.xml");
			if (core != null) {
				putIfPresent(doc, "Title", xmlText(core, "title"));
				putIfPresent(doc, "Subject", xmlText(core, "subject"));
				putIfPresent(doc, "Author", xmlText(core, "creator"));
				putIfPresent(doc, "Keywords", xmlText(core, "keywords"));
				putIfPresent(doc, "Last modified by", xmlText(core, "lastModifiedBy"));
				putIfPresent(doc, "Created", isoDate(xmlText(core, "created")));
				putIfPresent(doc, "Modified", isoDate(xmlText(core, "modified")));
				putIfPresent(doc, "Revision", xmlText(core, "revision"));
			}
			if (app != null) {
				String appName = xmlText(app, "Application");
				String appVersion = xmlText(app, "AppVersion");
				putIfPresent(doc, "Application", appName == null ? null : appName + (appVersion == null ? "" : " " + appVersion));
				putIfPresent(doc, "Company", xmlText(app, "Company"));
				putIfPresent(doc, "Pages", xmlText(app, "Pages"));
				putIfPresent(doc, "Words", xmlText(app, "Words"));
				putIfPresent(doc, "Characters", xmlText(app, "Characters"));
				putIfPresent(doc, "Slides", xmlText(app, "Slides"));
				putIfPresent(doc, "Hidden slides", xmlText(app, "HiddenSlides"));
				String minutes = xmlText(app, "TotalTime");
				if (minutes != null && !"0".equals(minutes))
					doc.put("Total editing time", minutes + " min");
			}
			if ("xlsx".equals(ext)) {
				long sheets = zip.stream().filter(e -> e.getName().matches("xl/worksheets/sheet\\d+\\.xml")).count();
				doc.put("Sheets", String.valueOf(sheets));
			}
		}
		if (doc.isEmpty())
			doc.put("Details", "No document properties stored in this file");
		return doc;
	}

	private static String isoDate(String raw) {
		if (raw == null)
			return null;
		try {
			return DATE_FORMAT.format(java.time.Instant.parse(raw.strip()));
		} catch (RuntimeException e) {
			return raw;
		}
	}

	private static Document readZipXml(ZipFile zip, String entryName) throws Exception {
		ZipEntry entry = zip.getEntry(entryName);
		if (entry == null)
			return null;
		byte[] bytes;
		try (InputStream in = zip.getInputStream(entry)) {
			bytes = in.readNBytes(OFFICE_XML_MAX_BYTES); // cap: a crafted entry could be a decompression bomb
		}
		DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
		factory.setNamespaceAware(true);
		// No DOCTYPE at all - blocks XXE/entity-expansion from a crafted file.
		factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
		factory.setXIncludeAware(false);
		factory.setExpandEntityReferences(false);
		return factory.newDocumentBuilder().parse(new ByteArrayInputStream(bytes));
	}

	private static String xmlText(Document doc, String localName) {
		NodeList nodes = doc.getElementsByTagNameNS("*", localName);
		return nodes.getLength() > 0 ? nodes.item(0).getTextContent() : null;
	}

	// ---------------------------------------------------------------- zip

	private static Map<String, String> zipInfo(Path path) throws IOException {
		Map<String, String> archive = new LinkedHashMap<>();
		// ZipFile reads only the central directory - nothing is decompressed.
		try (ZipFile zip = new ZipFile(path.toFile())) {
			long files = 0, folders = 0, uncompressed = 0, compressed = 0;
			boolean sizesKnown = true;
			List<String> firstEntries = new ArrayList<>();
			for (ZipEntry e : Collections.list(zip.entries())) {
				if (e.isDirectory()) {
					folders++;
				} else {
					files++;
					if (e.getSize() < 0 || e.getCompressedSize() < 0)
						sizesKnown = false;
					uncompressed += Math.max(0, e.getSize());
					compressed += Math.max(0, e.getCompressedSize());
				}
				if (firstEntries.size() < ZIP_LIST_LIMIT)
					firstEntries.add(e.getName());
			}
			archive.put("Files", String.format(Locale.ROOT, "%,d", files));
			archive.put("Folders", String.format(Locale.ROOT, "%,d", folders));
			if (sizesKnown) {
				archive.put("Uncompressed size", ByteSizeFormatter.format(uncompressed) + String.format(Locale.ROOT, " (%,d bytes)", uncompressed));
				if (uncompressed > 0)
					archive.put("Compression", String.format(Locale.ROOT, "%.1f%% smaller", 100.0 * (uncompressed - compressed) / uncompressed));
			}
			putIfPresent(archive, "Comment", zip.getComment());
			if (!firstEntries.isEmpty())
				archive.put(files + folders > ZIP_LIST_LIMIT ? "First " + ZIP_LIST_LIMIT + " entries" : "Entries",
						String.join("\n", firstEntries));
		}
		return archive;
	}

	// ---------------------------------------------------------------- text

	private static Map<String, String> textInfo(Path path, byte[] header) throws IOException {
		Charset charset = StandardCharsets.UTF_8;
		String encoding = null;
		if (header.length >= 3 && (header[0] & 0xff) == 0xEF && (header[1] & 0xff) == 0xBB && (header[2] & 0xff) == 0xBF) {
			encoding = "UTF-8 with BOM";
		} else if (header.length >= 2 && (header[0] & 0xff) == 0xFE && (header[1] & 0xff) == 0xFF) {
			charset = StandardCharsets.UTF_16;
			encoding = "UTF-16 BE";
		} else if (header.length >= 2 && (header[0] & 0xff) == 0xFF && (header[1] & 0xff) == 0xFE) {
			charset = StandardCharsets.UTF_16;
			encoding = "UTF-16 LE";
		}

		TextStats stats;
		try {
			stats = scanText(path, charset);
		} catch (CharacterCodingException e) {
			// Not valid UTF-8 - rescan as Latin-1, which accepts any byte sequence.
			stats = scanText(path, StandardCharsets.ISO_8859_1);
			encoding = "Not UTF-8 (legacy 8-bit encoding, e.g. Windows-1252)";
		}
		if (encoding == null)
			encoding = stats.asciiOnly ? "ASCII (valid UTF-8)" : "UTF-8";

		Map<String, String> text = new LinkedHashMap<>();
		text.put("Encoding", encoding);
		text.put("Lines", String.format(Locale.ROOT, "%,d", stats.lines));
		text.put("Words", String.format(Locale.ROOT, "%,d", stats.words));
		text.put("Characters", String.format(Locale.ROOT, "%,d", stats.chars));
		text.put("Longest line", String.format(Locale.ROOT, "%,d characters", stats.longestLine));
		text.put("Line endings", stats.lineEndings());
		text.put("Ends with newline", stats.chars == 0 ? "-" : stats.endsWithNewline ? "Yes" : "No");
		if (stats.truncated)
			text.put("Note", String.format(Locale.ROOT, "Counted the first %,d characters only", TEXT_SCAN_CHAR_LIMIT));
		return text;
	}

	private static final class TextStats {
		long lines, words, chars, longestLine, crlf, lf, cr;
		boolean asciiOnly = true, endsWithNewline, truncated;

		String lineEndings() {
			int kinds = (crlf > 0 ? 1 : 0) + (lf > 0 ? 1 : 0) + (cr > 0 ? 1 : 0);
			if (kinds == 0)
				return "None (single line)";
			if (kinds > 1)
				return String.format(Locale.ROOT, "Mixed (CRLF %,d / LF %,d / CR %,d)", crlf, lf, cr);
			return crlf > 0 ? "CRLF (Windows)" : lf > 0 ? "LF (Unix/macOS)" : "CR (classic Mac)";
		}
	}

	private static TextStats scanText(Path path, Charset charset) throws IOException {
		TextStats s = new TextStats();
		var decoder = charset.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
				.onUnmappableCharacter(CodingErrorAction.REPORT);
		try (BufferedReader reader = new BufferedReader(new InputStreamReader(Files.newInputStream(path), decoder))) {
			char[] buf = new char[64 * 1024];
			long lineLength = 0;
			boolean inWord = false, prevCr = false, firstChar = true;
			int n;
			while ((n = reader.read(buf)) > 0) {
				for (int i = 0; i < n; i++) {
					char c = buf[i];
					if (firstChar) {
						firstChar = false;
						if (c == '﻿')
							continue; // BOM isn't content
					}
					s.chars++;
					if (c > 127)
						s.asciiOnly = false;
					if (c == '\n') {
						if (prevCr) {
							s.cr--;
							s.crlf++;
						} else {
							s.lf++;
							s.lines++;
						}
						lineLength = 0;
					} else if (c == '\r') {
						s.cr++;
						s.lines++;
						lineLength = 0;
					} else {
						lineLength++;
						s.longestLine = Math.max(s.longestLine, lineLength);
					}
					boolean ws = Character.isWhitespace(c);
					if (!ws && !inWord)
						s.words++;
					inWord = !ws;
					prevCr = c == '\r';
					s.endsWithNewline = c == '\n' || c == '\r';
					if (s.chars >= TEXT_SCAN_CHAR_LIMIT) {
						s.truncated = true;
						break;
					}
				}
				if (s.truncated)
					break;
			}
			if (s.chars > 0 && !s.endsWithNewline)
				s.lines++; // last line without a trailing newline still counts
		}
		return s;
	}

	// ------------------------------------------------------------ checksums

	private Map<String, String> checksums(Path path, BasicFileAttributes attrs) throws IOException, NoSuchAlgorithmException {
		String key = path + "|" + attrs.size() + "|" + attrs.lastModifiedTime().toMillis();
		Map<String, String> cached = checksumCache.get(key);
		if (cached != null)
			return cached;

		MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
		MessageDigest md5 = MessageDigest.getInstance("MD5");
		try (InputStream in = Files.newInputStream(path)) {
			byte[] buf = new byte[256 * 1024];
			int n;
			while ((n = in.read(buf)) > 0) {
				sha256.update(buf, 0, n);
				md5.update(buf, 0, n);
			}
		}
		Map<String, String> result = new LinkedHashMap<>();
		result.put("SHA-256", HexFormat.of().formatHex(sha256.digest()));
		result.put("MD5", HexFormat.of().formatHex(md5.digest()));
		checksumCache.put(key, result);
		return result;
	}
}
