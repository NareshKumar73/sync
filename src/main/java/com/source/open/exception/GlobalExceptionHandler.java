package com.source.open.exception;

import java.io.FileNotFoundException;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.source.open.payload.ApiMessage;

import tools.jackson.core.JacksonException;

@RestControllerAdvice
public class GlobalExceptionHandler {

	@ExceptionHandler(ResourceNotFoundException.class)
	public ResponseEntity<ApiMessage> resourceNotFoundExceptionHandler(ResourceNotFoundException ex) {

		String message = ex.getMessage();

		ApiMessage apiMessage = new ApiMessage(message, false);
		return new ResponseEntity<>(apiMessage, HttpStatus.NOT_FOUND);
	}

	@ExceptionHandler(FileNotFoundException.class)
	public ResponseEntity<ApiMessage> fileNotFoundExceptionHandler(FileNotFoundException ex) {

		ApiMessage response = new ApiMessage();

		response.setMessage(ex.getMessage());

		return new ResponseEntity<>(response, HttpStatus.NOT_FOUND);
	}

	@ExceptionHandler(JacksonException.class)
	public ResponseEntity<ApiMessage> jsonProcessingExceptionHandler(JacksonException ex) {

		String message = ex.getMessage();

		ApiMessage apiMessage = new ApiMessage(message, false);
		return new ResponseEntity<>(apiMessage, HttpStatus.BAD_REQUEST);
	}

}
