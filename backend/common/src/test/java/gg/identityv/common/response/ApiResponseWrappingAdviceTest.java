package gg.identityv.common.response;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ApiResponseWrappingAdviceTest {

    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new SampleController())
            .setControllerAdvice(new ApiResponseWrappingAdvice())
            .build();

    @Test
    @DisplayName("DTO는 성공 응답 틀로 감싼다.")
    void wrapsDto() throws Exception {
        mvc.perform(get("/dto"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.name").value("matador"));
    }

    @Test
    @DisplayName("String과 파일 응답은 감싸지 않고 그대로 내보낸다.")
    void leavesStringAndResourceAsIs() throws Exception {
        mvc.perform(get("/string")).andExpect(status().isOk()).andExpect(content().string("ok"));
        mvc.perform(get("/resource")).andExpect(status().isOk()).andExpect(content().string("clip"));
    }

    record Sample(String name) {
    }

    @RestController
    static class SampleController {

        @GetMapping("/dto")
        Sample dto() {
            return new Sample("matador");
        }

        @GetMapping("/string")
        String string() {
            return "ok";
        }

        @GetMapping("/resource")
        Resource resource() {
            return new ByteArrayResource("clip".getBytes());
        }
    }
}
