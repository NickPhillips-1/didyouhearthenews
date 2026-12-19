package com.newsrater.controller;

import com.newsrater.dto.ManagementEvaluationBatchDto;
import com.newsrater.dto.ManagementEvaluationLabelRequest;
import com.newsrater.dto.ManagementEvaluationLabelResultDto;
import com.newsrater.dto.ManagementEvaluationSettingsDto;
import com.newsrater.dto.ManagementEvaluationSettingsRequest;
import com.newsrater.dto.ManagementPerformanceDto;
import com.newsrater.dto.ManagementPointDetailDto;
import com.newsrater.dto.ManagementVersionComparisonDto;
import com.newsrater.dto.ManagementVersionDto;
import com.newsrater.management.EvaluationService;
import com.newsrater.management.ManagementPerformanceService;
import com.newsrater.model.ReaderAccount;
import com.newsrater.service.AdminGate;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Algorithm performance: the measurements, the changes in them, the daily accuracy review, and the
 * record of algorithm versions. Every endpoint is for an administrator and is checked here, on the
 * server.
 *
 * <p>Reads come from stored measurements and never start a measurement, a grouping pass, or a page
 * fetch. Answering a review pair and changing the daily pair count are monitoring data rather than
 * changes to the website, so they need an administrator but not the write flag: nothing on this
 * controller changes what readers see or how articles are grouped.
 */
@RestController
@RequestMapping("/api/management")
public class ManagementPerformanceController {

    private final AdminGate gate;
    private final ManagementPerformanceService performance;
    private final EvaluationService evaluation;

    public ManagementPerformanceController(
            AdminGate gate, ManagementPerformanceService performance, EvaluationService evaluation) {
        this.gate = gate;
        this.performance = performance;
        this.evaluation = evaluation;
    }

    @GetMapping("/performance")
    public ManagementPerformanceDto performance(
            @RequestParam(required = false, defaultValue = "7d") String range,
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to,
            @RequestParam(required = false) String dataset,
            @RequestParam(required = false, defaultValue = "rolling") String baseline) {
        gate.requireAdmin();
        return performance.performance(range, from, to, dataset, baseline);
    }

    @GetMapping("/performance/metrics/{code}/points")
    public ManagementPointDetailDto points(
            @PathVariable String code,
            @RequestParam String at,
            @RequestParam(required = false, defaultValue = "DAY") String bucket,
            @RequestParam(required = false, defaultValue = "0") int page) {
        gate.requireAdmin();
        return performance.pointDetail(code, at, bucket, page);
    }

    @GetMapping("/performance/versions")
    public List<ManagementVersionDto> versions() {
        gate.requireAdmin();
        return performance.versions();
    }

    @GetMapping("/performance/versions/compare")
    public ManagementVersionComparisonDto compare(
            @RequestParam String first, @RequestParam String second) {
        gate.requireAdmin();
        return performance.compare(first, second);
    }

    @GetMapping("/evaluation/today")
    public ManagementEvaluationBatchDto today() {
        gate.requireAdmin();
        return evaluation.today();
    }

    @PostMapping("/evaluation/pairs/{pairId}/label")
    public ManagementEvaluationLabelResultDto label(
            @PathVariable long pairId, @RequestBody ManagementEvaluationLabelRequest request) {
        ReaderAccount account = gate.requireAdmin();
        return evaluation.label(pairId, request, account.getEmail());
    }

    @GetMapping("/evaluation/settings")
    public ManagementEvaluationSettingsDto settings() {
        gate.requireAdmin();
        return evaluation.settings();
    }

    @PutMapping("/evaluation/settings")
    public ManagementEvaluationSettingsDto updateSettings(
            @RequestBody ManagementEvaluationSettingsRequest request) {
        ReaderAccount account = gate.requireAdmin();
        return evaluation.updateSettings(request, account.getEmail());
    }
}
