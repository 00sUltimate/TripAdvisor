package com.ultimate00s.tripadvisor.common.error;

import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

class GlobalExceptionHandlerTests {

    @RestController
    static class ThrowingController {
        @GetMapping("/test/business")
        String business() {
            throw new BusinessException(ErrorCode.ERR_NOT_FOUND);
        }

        @GetMapping("/test/business-5xx")
        String business5xx() {
            throw new BusinessException(ErrorCode.ERR_INTERNAL, "secret");
        }

        @GetMapping("/test/status-5xx")
        String status5xx() {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "secret-detail");
        }

        @GetMapping("/test/status-401")
        String status401() {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }

        @GetMapping("/test/status-403")
        String status403() {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }

        @GetMapping("/test/typed")
        String typed(@RequestParam int n) {
            return String.valueOf(n);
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
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.code").value("ERR_NOT_FOUND"));
    }

    @Test
    void unsupportedMethodReturns405WithCode() throws Exception {
        mockMvc.perform(post("/test/business"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.code").value("ERR_METHOD_NOT_ALLOWED"));
    }

    @Test
    void parameterTypeMismatchReturns400WithCode() throws Exception {
        mockMvc.perform(get("/test/typed").param("n", "not-a-number"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ERR_INVALID_INPUT"));
    }

    @Test
    void businessExceptionMapsToItsErrorCode() throws Exception {
        mockMvc.perform(get("/test/business"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ERR_NOT_FOUND"));
    }

    @Test
    void unexpectedExceptionReturns500WithoutLeakingMessage() throws Exception {
        mockMvc.perform(get("/test/unexpected"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("ERR_INTERNAL"))
                .andExpect(content().string(not(containsString("secret-internal-detail"))));
    }

    @Test
    void standardMvcServerErrorDoesNotLeakDetail() throws Exception {
        mockMvc.perform(get("/test/status-5xx"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("ERR_INTERNAL"))
                .andExpect(content().string(not(containsString("secret-detail"))));
    }

    @Test
    void standardMvc401And403MapToAuthCodes() throws Exception {
        mockMvc.perform(get("/test/status-401"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("ERR_UNAUTHORIZED"));
        mockMvc.perform(get("/test/status-403"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ERR_FORBIDDEN"));
    }

    @Test
    void serverErrorBusinessExceptionDoesNotLeakDetail() throws Exception {
        mockMvc.perform(get("/test/business-5xx"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("ERR_INTERNAL"))
                .andExpect(content().string(not(containsString("secret"))));
    }
}
