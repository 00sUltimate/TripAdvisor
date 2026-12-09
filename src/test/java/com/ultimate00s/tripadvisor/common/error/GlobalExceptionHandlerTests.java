package com.ultimate00s.tripadvisor.common.error;

import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

class GlobalExceptionHandlerTests {

    @RestController
    static class ThrowingController {
        @GetMapping("/test/business")
        String business() {
            throw new BusinessException(ErrorCode.NOT_FOUND);
        }

        @GetMapping("/test/business-5xx")
        String business5xx() {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "secret");
        }

        @GetMapping("/test/unexpected")
        String unexpected() {
            throw new RuntimeException("secret-internal-detail");
        }
    }

    // spring-boot-starter-webmvc-test 를 추가하지 않기 위해 @WebMvcTest 대신 standalone MockMvc 를 쓴다.
    MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(new ThrowingController())
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void unknownPathReturns404() throws Exception {
        mockMvc.perform(get("/does-not-exist")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    void businessExceptionMapsToItsErrorCode() throws Exception {
        mockMvc.perform(get("/test/business"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    void unexpectedExceptionReturns500WithoutLeakingMessage() throws Exception {
        mockMvc.perform(get("/test/unexpected"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(content().string(not(containsString("secret-internal-detail"))));
    }

    @Test
    void serverErrorBusinessExceptionDoesNotLeakDetail() throws Exception {
        mockMvc.perform(get("/test/business-5xx"))
                .andExpect(status().isInternalServerError())
                .andExpect(content().string(not(containsString("secret"))));
    }
}
