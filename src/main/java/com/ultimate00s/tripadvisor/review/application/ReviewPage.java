package com.ultimate00s.tripadvisor.review.application;

import com.ultimate00s.tripadvisor.review.domain.Review;
import java.util.List;

public record ReviewPage(List<Review> items, int page, int size, long totalCount) {
}
