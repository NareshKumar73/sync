package com.source.open.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;
import org.springframework.stereotype.Service;

import com.source.open.dto.FileMeta;

import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import net.coobird.thumbnailator.Thumbnails;
import net.coobird.thumbnailator.tasks.UnsupportedFormatException;

@Log4j2
@RequiredArgsConstructor
@Service
public class ThumbnailService {

	private static final int THUMB_SIZE = 320;

	private final FileService fs;

	// Detected lazily, once - null means "not checked yet".
	private volatile Boolean ffmpegAvailable;

	// "code:mtime" of files ffmpeg produced no thumbnail for.
	private final Set<String> failedFfmpegThumbnails = ConcurrentHashMap.newKeySet();

	public Path getThumbnailDir() throws IOException {
		return fs.createFolder(fs.getData().resolve("thumbnails"));
	}

	/**
	 * Returns a cached thumbnail file for the given file, generating and
	 * caching it first if missing or stale (source modified since caching).
	 * Returns null if this file type isn't thumbnailable (not image/video/audio),
	 * generation failed (e.g. audio without album art), or ffmpeg is unavailable.
	 */
	public Path getOrCreateThumbnail(FileMeta fm) throws IOException {
		MediaType mime = MediaTypeFactory.getMediaType(fm.getName()).orElse(MediaType.APPLICATION_OCTET_STREAM);
		boolean isImage = "image".equals(mime.getType());
		boolean isVideo = "video".equals(mime.getType());
		boolean isAudio = "audio".equals(mime.getType());
		if (!isImage && !isVideo && !isAudio)
			return null;

		// SVG is already a small vector file - serve it as-is instead of rasterizing.
		if ("svg+xml".equals(mime.getSubtype()))
			return fm.getPath();

		Path cacheFile = getThumbnailDir().resolve(fm.getCode() + ".jpg");

		if (Files.exists(cacheFile) && Files.getLastModifiedTime(cacheFile).toMillis() >= fm.getLastModifiedEpoch())
			return cacheFile;

		if (isImage) {
			try {
				generateImageThumbnail(fm.getPath(), cacheFile);
			} catch (UnsupportedFormatException e) {
				// shortcut: ImageIO has no reader for ico/webp/avif etc. - browsers render
				// these natively, so serve the original; add TwelveMonkeys if large webp/avif photos become common.
				return fm.getPath();
			}
		} else {
			// Remember failures (audio without embedded art, undecodable video) per
			// file version, so every grid render doesn't re-spawn ffmpeg for them.
			String failureKey = fm.getCode() + ":" + fm.getLastModifiedEpoch();
			if (failedFfmpegThumbnails.contains(failureKey) || !isFfmpegAvailable())
				return null;
			generateFfmpegThumbnail(fm.getPath(), cacheFile, isAudio);
			if (!Files.exists(cacheFile))
				failedFfmpegThumbnails.add(failureKey);
		}

		return Files.exists(cacheFile) ? cacheFile : null;
	}

	private void generateImageThumbnail(Path source, Path dest) throws IOException {
		// Generate to a temp file first, then move into place - a reader racing
		// the write (another request for the same thumbnail) must never see a
		// partially-written cache file. The temp name must still end in
		// ".jpg" - Thumbnailator's toFile() silently appends the output
		// format's extension when the given filename doesn't already end in
		// one matching it (e.g. "x.jpg.tmp" would actually be written to
		// "x.jpg.tmp.jpg"), which would make the move below fail to find it.
		Path tmp = dest.resolveSibling("tmp-" + dest.getFileName());
		Thumbnails.of(source.toFile()).size(THUMB_SIZE, THUMB_SIZE).outputFormat("jpg").toFile(tmp.toFile());
		Files.move(tmp, dest, StandardCopyOption.REPLACE_EXISTING);
	}

	/**
	 * Video: grabs the frame at 1s. Audio: extracts embedded album art, which
	 * ffmpeg exposes as a single-frame video stream at t=0 (so no seek); files
	 * without art just make ffmpeg exit non-zero.
	 */
	private void generateFfmpegThumbnail(Path source, Path dest, boolean isAudio) {
		// ffmpeg's image2 muxer infers the output codec from the output
		// filename's extension - it must end in ".jpg", not ".tmp", or frame
		// extraction silently fails (same pitfall as Thumbnailator's toFile()
		// in generateImageThumbnail above).
		Path tmp = dest.resolveSibling("tmp-" + dest.getFileName());
		List<String> command = new ArrayList<>(List.of("ffmpeg", "-y"));
		if (!isAudio)
			command.addAll(List.of("-ss", "00:00:01"));
		command.addAll(List.of("-i", source.toString()));
		if (isAudio)
			command.add("-an");
		command.addAll(List.of("-frames:v", "1", "-vf", "scale=" + THUMB_SIZE + ":-1", tmp.toString()));
		try {
			Process process = new ProcessBuilder(command)
					.redirectErrorStream(true)
					.start();
			String output = new String(process.getInputStream().readAllBytes());
			boolean finished = process.waitFor(15, TimeUnit.SECONDS);
			if (finished && process.exitValue() == 0 && Files.exists(tmp)) {
				Files.move(tmp, dest, StandardCopyOption.REPLACE_EXISTING);
			} else {
				process.destroyForcibly();
				Files.deleteIfExists(tmp);
				if (isAudio)
					log.debug("No album art extracted from {} (finished={}): {}", source, finished, output);
				else
					log.warn("ffmpeg failed to generate a thumbnail for {} (finished={}): {}", source, finished, output);
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		} catch (IOException e) {
			log.warn("Failed to generate video thumbnail for {}", source, e);
		}
	}

	private boolean isFfmpegAvailable() {
		if (ffmpegAvailable == null) {
			synchronized (this) {
				if (ffmpegAvailable == null) {
					ffmpegAvailable = detectFfmpeg();
					if (!ffmpegAvailable)
						log.warn("ffmpeg not found on PATH - video thumbnails will be unavailable");
				}
			}
		}
		return ffmpegAvailable;
	}

	private boolean detectFfmpeg() {
		try {
			Process process = new ProcessBuilder("ffmpeg", "-version").start();
			boolean finished = process.waitFor(5, TimeUnit.SECONDS);
			if (!finished) {
				process.destroyForcibly();
				return false;
			}
			return process.exitValue() == 0;
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return false;
		} catch (IOException e) {
			return false;
		}
	}

}
