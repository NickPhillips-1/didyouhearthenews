package com.newsrater.repository;

import com.newsrater.model.Bias;
import java.util.Map;

/**
 * Latest proposal for each registrable domain. Abstains are omitted.
 * This read does not write {@code dim_outlet}.
 */
@FunctionalInterface
public interface ProposalLean {

    Map<String, Bias> latestNonAbstain();
}
