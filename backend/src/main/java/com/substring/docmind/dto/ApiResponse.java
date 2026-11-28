package com.substring.docmind.dto;

import lombok.*;

import java.time.LocalDateTime;
@AllArgsConstructor
@NoArgsConstructor
@Builder
@Getter
@Setter
public class ApiResponse<T>{

    private Boolean success;
    private String message;
    private T data;
    private LocalDateTime timestamp;
}
