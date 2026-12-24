package antebellum.intel.saw;

import java.util.List;
import java.util.Random;

/**
 * Weighted random choice for war-mission targets.
 * Equal weights keep an even chance. A weight of 0 or less is skipped.
 */
public class SAWTargetWeights {

	public static final int START = 10;

	private SAWTargetWeights() {
	}

	public static int pick(Random random, int[] weights) {
		if (weights == null || weights.length == 0) return -1;
		int total = 0;
		for (int i = 0; i < weights.length; i++) {
			if (weights[i] > 0) total += weights[i];
		}
		if (total <= 0) return random.nextInt(weights.length);
		int roll = random.nextInt(total);
		int seen = 0;
		for (int i = 0; i < weights.length; i++) {
			if (weights[i] <= 0) continue;
			seen += weights[i];
			if (roll < seen) return i;
		}
		return weights.length - 1;
	}

	public static int pickFrom(Random random, List<Integer> indices, int[] weights) {
		if (indices == null || indices.isEmpty()) return -1;
		int[] slice = new int[indices.size()];
		for (int i = 0; i < indices.size(); i++) {
			int index = indices.get(i).intValue();
			slice[i] = index >= 0 && index < weights.length ? weights[index] : SAWTargetWeights.START;
		}
		int picked = pick(random, slice);
		if (picked < 0) return -1;
		return indices.get(picked).intValue();
	}
}
