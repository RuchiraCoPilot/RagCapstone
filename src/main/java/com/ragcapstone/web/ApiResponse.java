package com.ragcapstone.web;

import com.ragcapstone.error.ErrorResponse;

/** The success envelope: the payload and the request ID, mirroring the error envelope. */
public record ApiResponse<T>(T data, ErrorResponse.Meta meta) {}
