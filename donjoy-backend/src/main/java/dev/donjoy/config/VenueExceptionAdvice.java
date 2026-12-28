package dev.donjoy.config;

import dev.donjoy.controller.VenueController;
import dev.donjoy.controller.BookingController;
import dev.donjoy.dto.Result;
import dev.donjoy.service.VenueException;
import lombok.Getter;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice(assignableTypes = {VenueController.class, BookingController.class})
public class VenueExceptionAdvice {
    @Getter
    public static class Failure extends Result {
        private final String errorCode;

        public Failure(String code, String message) {
            super(false,message,null,null);
            this.errorCode = code;
        }
    }

    @ExceptionHandler(VenueException.class)
    public ResponseEntity<Result> business(VenueException e) {
        return ResponseEntity.status(e.getStatus()).body(new Failure(e.getCode(),e.getMessage()));
    }

    @ExceptionHandler({MissingServletRequestParameterException.class,
            MethodArgumentTypeMismatchException.class, HttpMessageNotReadableException.class})
    public ResponseEntity<Result> input(Exception e) {
        return ResponseEntity.badRequest().body(new Failure("INVALID_PARAMETER",
                "请检查请求体、必填参数、编号和日期格式 yyyy-MM-dd"));
    }
}
