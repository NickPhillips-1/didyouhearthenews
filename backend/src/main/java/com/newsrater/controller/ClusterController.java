package com.newsrater.controller;

import com.newsrater.cluster.ClusterReviewService;
import com.newsrater.dto.ClusterMergeRequest;
import com.newsrater.dto.ClusterReassignRequest;
import com.newsrater.dto.ClusterReviewDto;
import com.newsrater.dto.ClusterSplitRequest;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Review queue. There is no login wall; the actor is the reviewer id, defaulting to local. */
@RestController
@RequestMapping("/api/cluster")
public class ClusterController {

    private final ClusterReviewService reviews;

    public ClusterController(ClusterReviewService reviews) {
        this.reviews = reviews;
    }

    @GetMapping("/review")
    public List<ClusterReviewDto> review(
            @RequestHeader(value = "X-Reviewer-Id", required = false) String reviewer) {
        return reviews.queue();
    }

    @PostMapping("/review/{membershipId}/approve")
    public ResponseEntity<Void> approve(
            @PathVariable long membershipId,
            @RequestHeader(value = "X-Reviewer-Id", required = false) String reviewer) {
        if (!reviews.approve(membershipId, actor(reviewer))) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Review item not found");
        }
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/review/all")
    public ResponseEntity<Void> reviewAll(
            @RequestHeader(value = "X-Reviewer-Id", required = false) String reviewer) {
        reviews.rejectAll(actor(reviewer));
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/review/{membershipId}/reject")
    public ResponseEntity<Void> reject(
            @PathVariable long membershipId,
            @RequestHeader(value = "X-Reviewer-Id", required = false) String reviewer) {
        if (!reviews.reject(membershipId, actor(reviewer))) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Review item not found");
        }
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/review/merge")
    public ResponseEntity<Void> merge(
            @RequestBody ClusterMergeRequest request,
            @RequestHeader(value = "X-Reviewer-Id", required = false) String reviewer) {
        if (!reviews.merge(request.survivorEventId(), request.absorbedEventId(), actor(reviewer))) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Event not found");
        }
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/review/split")
    public ResponseEntity<Void> split(
            @RequestBody ClusterSplitRequest request,
            @RequestHeader(value = "X-Reviewer-Id", required = false) String reviewer) {
        if (!reviews.split(request.eventId(), request.articleKeys(), actor(reviewer))) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Event not found");
        }
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/review/reassign")
    public ResponseEntity<Void> reassign(
            @RequestBody ClusterReassignRequest request,
            @RequestHeader(value = "X-Reviewer-Id", required = false) String reviewer) {
        if (!reviews.reassign(request.membershipId(), request.destinationEventId(), actor(reviewer))) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Review item not found");
        }
        return ResponseEntity.noContent().build();
    }

    private static String actor(String reviewer) {
        if (reviewer == null || reviewer.isBlank()) {
            return "local";
        }
        return reviewer.trim();
    }
}
