package com.zhongjun.dts.web;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class SpaController {

    @GetMapping({"/", "/dashboard", "/datasources", "/tasks", "/tasks/{id}"})
    public String index() {
        return "forward:/index.html";
    }
}
