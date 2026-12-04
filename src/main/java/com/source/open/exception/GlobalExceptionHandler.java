package com.source.open.exception;

import java.io.FileNotFoundException;
import java.nio.file.InvalidPathException;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.source.open.dto.ApiMessage;

import jakarta.validation.ConstraintViolationException;
import tools.jackson.core.JacksonException;

@RestControllerAdvice
public class GlobalExceptionHandler {

	// @Validated-driven @RequestParam/@PathVariable constraints (e.g.
	// NetworkController's sizeMB clamp) fail via this exception instead of
	// Spring's own HandlerMethodValidationException, and are otherwise
	// unhandled, resulting in a 500 - map it to 400 like other bad input.
	@ExceptionHandler(ConstraintViolationException.class)
	public ResponseEntity<ApiMessage> constraintViolationExceptionHandler(ConstraintViolationException ex) {

		ApiMessage apiMessage = new ApiMessage(ex.getMessage(), false);
		return new ResponseEntity<>(apiMessage, HttpStatus.BAD_REQUEST);
	}

	@ExceptionHandler(ResourceNotFoundException.class)
	public ResponseEntity<ApiMessage> resourceNotFoundExceptionHandler(ResourceNotFoundException ex) {

		String message = ex.getMessage();

		ApiMessage apiMessage = new ApiMessage(message, false);
		return new ResponseEntity<>(apiMessage, HttpStatus.NOT_FOUND);
	}

	@ExceptionHandler(FileNotFoundException.class)
	public ResponseEntity<ApiMessage> fileNotFoundExceptionHandler(FileNotFoundException ex) {

		ApiMessage response = new ApiMessage(ex.getMessage(), false);

		return new ResponseEntity<>(response, HttpStatus.NOT_FOUND);
	}

	// A client-supplied name the OS can't represent (on Windows: a trailing
	// space, or ':' outside a drive letter) - bad input, not a server fault.
	@ExceptionHandler(InvalidPathException.class)
	public ResponseEntity<ApiMessage> invalidPathExceptionHandler(InvalidPathException ex) {
		return new ResponseEntity<>(new ApiMessage("Invalid file or folder name", false), HttpStatus.BAD_REQUEST);
	}

	@ExceptionHandler(JacksonException.class)
	public ResponseEntity<ApiMessage> jsonProcessingExceptionHandler(JacksonException ex) {

		String message = ex.getMessage();

		ApiMessage apiMessage = new ApiMessage(message, false);
		return new ResponseEntity<>(apiMessage, HttpStatus.BAD_REQUEST);
	}

}
