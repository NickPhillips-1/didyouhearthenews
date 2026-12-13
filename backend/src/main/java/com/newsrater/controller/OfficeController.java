package com.newsrater.controller;

import com.newsrater.dto.OfficeRosterDto;
import com.newsrater.office.OfficeService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/office")
public class OfficeController {

    private final OfficeService officeService;

    public OfficeController(OfficeService officeService) {
        this.officeService = officeService;
    }

    @GetMapping
    public OfficeRosterDto roster() {
        return officeService.roster();
    }
}
