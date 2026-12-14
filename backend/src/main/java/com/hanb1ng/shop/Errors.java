package com.hanb1ng.shop;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestControllerAdvice
public class Errors {

  public record Problem(int code, String message) {}

  public static void write(HttpServletResponse res, int status, String message) throws IOException {
    res.setStatus(status);
    res.setContentType("application/json;charset=UTF-8");
    new ObjectMapper().writeValue(res.getOutputStream(), new Problem(status, message));
  }

  @ExceptionHandler({
    MethodArgumentNotValidException.class,
    MethodArgumentTypeMismatchException.class,
    HandlerMethodValidationException.class,
    HttpMessageNotReadableException.class,
    IllegalArgumentException.class,
  })
  @ResponseStatus(HttpStatus.BAD_REQUEST)
  Problem invalid() {
    return new Problem(400, "请检查填写内容和参数格式");
  }

  @ExceptionHandler(DataIntegrityViolationException.class)
  @ResponseStatus(HttpStatus.CONFLICT)
  Problem conflict() {
    return new Problem(409, "数据重复或存在关联记录");
  }

  @ExceptionHandler(AuthenticationException.class)
  @ResponseStatus(HttpStatus.UNAUTHORIZED)
  Problem unauthorized() {
    return new Problem(401, "用户名或密码错误");
  }

  @ExceptionHandler(ResponseStatusException.class)
  ResponseEntity<Problem> failure(ResponseStatusException e) {
    return ResponseEntity.status(e.getStatusCode()).body(
      new Problem(e.getStatusCode().value(), e.getReason())
    );
  }
}
