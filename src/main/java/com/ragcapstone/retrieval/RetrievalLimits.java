package com.ragcapstone.retrieval;

import com.ragcapstone.config.RetrievalProperties;
import com.ragcapstone.error.ValidationError;

/** The top-k and similarity threshold a call uses, after defaults and range checks. */
public record RetrievalLimits(int topK, double similarityThreshold) {

  public static RetrievalLimits resolve(RetrievalRequest request, RetrievalProperties props) {
    int topK = request.topK() == null ? props.topK() : request.topK();
    double threshold =
        request.similarityThreshold() == null
            ? props.similarityThreshold()
            : request.similarityThreshold();
    if (topK < 1 || topK > props.maxTopK()) {
      throw new ValidationError("topK must be a whole number from 1 to " + props.maxTopK() + ".");
    }
    if (Double.isNaN(threshold) || threshold < 0.0 || threshold > 1.0) {
      throw new ValidationError("similarityThreshold must be a number from 0.0 to 1.0.");
    }
    return new RetrievalLimits(topK, threshold);
  }
}
