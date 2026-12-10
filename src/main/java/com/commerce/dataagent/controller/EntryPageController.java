package com.commerce.dataagent.controller;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class EntryPageController {

    @GetMapping({"/", "/shop", "/shop/"})
    String shop() {
        return "redirect:/shop/index.html";
    }

    @GetMapping({"/admin", "/admin/"})
    String admin() {
        return "redirect:/admin/index.html";
    }
}
