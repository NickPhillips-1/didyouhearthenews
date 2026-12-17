package com.newsrater.office;

import java.util.List;

/** One page of the Congress.gov member list. */
public record CongressPage(List<ParsedHolder> members, boolean hasNext) {
}
