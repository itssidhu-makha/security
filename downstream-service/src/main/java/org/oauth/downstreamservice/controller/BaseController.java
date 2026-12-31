package org.oauth.downstreamservice.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/")
public class BaseController {

    @GetMapping("/")
    public String home(){
        return "Welcome to downstream service. you can only access /api/orders via a valid token form api gateway";
    }
}
