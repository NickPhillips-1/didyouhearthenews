package com.newsrater.controller;

import com.newsrater.cluster.ClusterReviewService;
import com.newsrater.cluster.ClusterWatchService;
import com.newsrater.dto.ClusterMergeRequest;
import com.newsrater.dto.ClusterReassignRequest;
import com.newsrater.dto.ClusterReviewDto;
import com.newsrater.dto.ClusterSplitRequest;
import com.newsrater.dto.ClusterWatchDto;
import com.newsrater.model.ReaderAccount;
import com.newsrater.service.AdminGate;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Cluster watch and the review queue. Both require an administrator session. */
@RestController
@RequestMapping("/api/cluster")
public class ClusterController {

    private final ClusterReviewService reviews;
    private final ClusterWatchService watch;
    private final AdminGate gate;

    public ClusterController(ClusterReviewService reviews, ClusterWatchService watch, AdminGate gate) {
        this.reviews = reviews;
        this.watch = watch;
        this.gate = gate;
    }

    @GetMapping("/watch")
    public ClusterWatchDto watch() {
        gate.requireAdmin();
        return watch.snapshot();
    }

    @GetMapping("/review")
    public List<ClusterReviewDto> review() {
        gate.requireAdmin();
        return reviews.queue();
    }

    @PostMapping("/review/{membershipId}/approve")
    public ResponseEntity<Void> approve(@PathVariable long membershipId) {
        if (!reviews.approve(membershipId, writer())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Review item not found");
        }
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/review/all")
    public ResponseEntity<Void> reviewAll() {
        reviews.rejectAll(writer());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/review/{membershipId}/reject")
    public ResponseEntity<Void> reject(@PathVariable long membershipId) {
        if (!reviews.reject(membershipId, writer())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Review item not found");
        }
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/review/merge")
    public ResponseEntity<Void> merge(@RequestBody ClusterMergeRequest request) {
        if (!reviews.merge(request.survivorEventId(), request.absorbedEventId(), writer())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Event not found");
        }
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/review/split")
    public ResponseEntity<Void> split(@RequestBody ClusterSplitRequest request) {
        if (!reviews.split(request.eventId(), request.articleKeys(), writer())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Event not found");
        }
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/review/reassign")
    public ResponseEntity<Void> reassign(@RequestBody ClusterReassignRequest request) {
        if (!reviews.reassign(request.membershipId(), request.destinationEventId(), writer())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Review item not found");
        }
        return ResponseEntity.noContent().build();
    }

    private String writer() {
        ReaderAccount account = gate.requireWriter();
        return account.getEmail();
    }
}
