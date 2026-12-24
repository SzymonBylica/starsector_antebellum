package antebellum.intel.saw;

import java.util.List;
import java.util.Locale;
import java.util.Random;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.JumpPointAPI;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.StarSystemAPI;

/**
 * Commerce-raid targets. A system target waits in hyperspace around that system.
 * A jump-point target waits around that jump point inside the system.
 * Yma's two jump points share the id {@code viscacha_jump}, so those are matched by name.
 * Corvus, Naraka, and Arcadia each have one named in-system jump point.
 * Yma is the system {@code yma}, not the Naraka world Yama.
 */
public class SAWCommerceRaidTargets {

	public static final String[] KEYS = {
			"corvus", "aztlan", "valhalla", "yma", "naraka", "arcadia",
			"jangala_jump",
			"aztlan_jump_point_alpha", "aztlan_jump_point_beta",
			"valkyrie_jump", "ragnar_jump",
			"viscacha", "yma_b_jump",
			"naraka_jump", "syrinx_passage",
	};

	public static final String[] NAMES = {
			"Corvus", "Aztlan", "Valhalla", "Yma", "Naraka", "Arcadia",
			"Jangala Jump-point",
			"Aztlan Inner System Jump-point", "Aztlan Outer System Jump-point",
			"Valkyrie Jump-point", "Ragnar Jump-point",
			"Viscacha Jump-point", "Yma B Jump-point",
			"Naraka Jump-point", "Syrinx Passage",
	};

	public static final String[] SYSTEM_IDS = {
			"corvus", "aztlan", "valhalla", "yma", "naraka", "arcadia",
			"corvus",
			"aztlan", "aztlan",
			"valhalla", "valhalla",
			"yma", "yma",
			"naraka", "arcadia",
	};

	public static final String[] SYSTEM_NAMES = {
			"Corvus", "Aztlan", "Valhalla", "Yma", "Naraka", "Arcadia",
			"Corvus",
			"Aztlan", "Aztlan",
			"Valhalla", "Valhalla",
			"Yma", "Yma",
			"Naraka", "Arcadia",
	};

	/** True when the raider waits in hyperspace around the system. */
	public static final boolean[] SYSTEM_TARGET = {
			true, true, true, true, true, true,
			false,
			false, false,
			false, false,
			false, false,
			false, false,
	};

	public static final String[] JUMP_IDS = {
			"", "", "", "", "", "",
			"jangala_jump",
			"aztlan_jump_point_alpha", "aztlan_jump_point_beta",
			"valkyrie_jump", "ragnar_jump",
			"viscacha_jump", "viscacha_jump",
			"naraka_jump", "syrinx_passage",
	};

	public static final String[] JUMP_NAMES = {
			"", "", "", "", "", "",
			"Jangala Jump-point",
			"Aztlan Inner System Jump-point", "Aztlan Outer System Jump-point",
			"Valkyrie Jump-point", "Ragnar Jump-point",
			"Viscacha Jump-point", "Yma B Jump-point",
			"Naraka Jump-point", "Syrinx Passage",
	};

	/**
	 * Random-raid weights. Hyperspace system targets are 20. Valhalla targets are doubled again:
	 * the Valhalla hyperspace target is 40, and the Valhalla jump points are 20.
	 * Other in-system jump targets stay 10. Named debug spawns do not use these weights.
	 */
	public static final int[] WEIGHTS = {
			20, 20, 40, 20, 20, 20,
			10,
			10, 10,
			20, 20,
			10, 10,
			10, 10,
	};

	private SAWCommerceRaidTargets() {
	}

	public static int targetCount() {
		return KEYS.length;
	}

	public static int pickWeighted(Random random) {
		return SAWTargetWeights.pick(random, WEIGHTS);
	}

	public static int findTarget(String token) {
		String norm = normalize(token);
		if (norm.length() == 0) return -1;
		for (int i = 0; i < KEYS.length; i++) {
			if (norm.equals(normalize(KEYS[i])) || norm.equals(normalize(NAMES[i]))) return i;
			if (JUMP_IDS[i].length() > 0 && norm.equals(normalize(JUMP_IDS[i]))
					&& countJumpId(JUMP_IDS[i]) == 1) {
				return i;
			}
		}
		if ("jangala".equals(norm)) return findTarget("corvus");
		if ("chicomoztoc".equals(norm)) return findTarget("aztlan");
		return -1;
	}

	/**
	 * Longest target name or id at the start of the argument string.
	 * Returns the match length in the original string, or -1.
	 */
	public static int matchPrefix(String raw, int[] indexOut) {
		if (raw == null) return -1;
		String trimmed = raw.trim();
		int bestIndex = -1;
		int bestLength = -1;
		for (int i = 0; i < KEYS.length; i++) {
			int length = prefixLength(trimmed, NAMES[i]);
			if (length < 0) length = prefixLength(trimmed, KEYS[i]);
			if (length < 0 && JUMP_IDS[i].length() > 0 && countJumpId(JUMP_IDS[i]) == 1) {
				length = prefixLength(trimmed, JUMP_IDS[i]);
			}
			if (length > bestLength) {
				bestLength = length;
				bestIndex = i;
			}
		}
		int jangala = prefixLength(trimmed, "jangala");
		if (jangala > bestLength && prefixLength(trimmed, "jangala_jump") < 0
				&& prefixLength(trimmed, "Jangala Jump-point") < 0) {
			bestLength = jangala;
			bestIndex = findTarget("corvus");
		}
		int chicomoztoc = prefixLength(trimmed, "chicomoztoc");
		if (chicomoztoc > bestLength) {
			bestLength = chicomoztoc;
			bestIndex = findTarget("aztlan");
		}
		if (bestIndex < 0) return -1;
		indexOut[0] = bestIndex;
		return bestLength;
	}

	public static StarSystemAPI findSystem(String systemId) {
		if (systemId == null) return null;
		String norm = normalize(systemId);
		List<StarSystemAPI> systems = Global.getSector().getStarSystems();
		for (int i = 0; i < systems.size(); i++) {
			StarSystemAPI system = systems.get(i);
			if (system == null) continue;
			if (norm.equals(normalize(system.getId())) || norm.equals(normalize(system.getName()))
					|| norm.equals(normalize(system.getBaseName()))) {
				return system;
			}
		}
		return Global.getSector().getStarSystem(systemId);
	}

	public static SectorEntityToken waitEntity(int index) {
		if (index < 0 || index >= KEYS.length) return null;
		StarSystemAPI system = findSystem(SYSTEM_IDS[index]);
		if (system == null) return null;
		if (SYSTEM_TARGET[index]) return hyperJump(system);
		return findJump(system, JUMP_IDS[index], JUMP_NAMES[index]);
	}

	/** Hyperspace-side jump point for a system target. Falls back to the hyperspace anchor. */
	public static SectorEntityToken hyperJump(StarSystemAPI system) {
		if (system == null) return null;
		LocationAPI hyper = Global.getSector().getHyperspace();
		if (hyper != null) {
			List<SectorEntityToken> jumps = hyper.getJumpPoints();
			if (jumps != null) {
				for (int i = 0; i < jumps.size(); i++) {
					SectorEntityToken jump = jumps.get(i);
					if (!(jump instanceof JumpPointAPI)) continue;
					if (((JumpPointAPI) jump).getDestinationStarSystem() == system) return jump;
				}
			}
		}
		return system.getHyperspaceAnchor();
	}

	public static SectorEntityToken findJump(StarSystemAPI system, String jumpId, String jumpName) {
		if (system == null) return null;
		List<SectorEntityToken> jumps = system.getJumpPoints();
		if (jumps != null && jumpName != null && jumpName.length() > 0) {
			for (int i = 0; i < jumps.size(); i++) {
				SectorEntityToken jump = jumps.get(i);
				if (jump != null && jumpName.equals(jump.getName()) && jump.getContainingLocation() == system) {
					return jump;
				}
			}
		}
		if (jumpId == null || jumpId.length() == 0 || countJumpId(jumpId) != 1) return null;
		SectorEntityToken byId = system.getEntityById(jumpId);
		if (byId != null && byId.getContainingLocation() == system) return byId;
		return null;
	}

	public static String describeTargets() {
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < KEYS.length; i++) {
			if (i > 0) sb.append("; ");
			sb.append(NAMES[i]).append(" [").append(KEYS[i]).append("]");
			if (SYSTEM_TARGET[i]) sb.append(" system");
			else sb.append(" jump point");
		}
		return sb.toString();
	}

	protected static int countJumpId(String jumpId) {
		int count = 0;
		for (int i = 0; i < JUMP_IDS.length; i++) {
			if (jumpId.equals(JUMP_IDS[i])) count++;
		}
		return count;
	}

	protected static int prefixLength(String raw, String name) {
		if (raw == null || name == null || name.length() == 0) return -1;
		if (raw.length() < name.length()) return -1;
		if (!raw.regionMatches(true, 0, name, 0, name.length())) return -1;
		if (raw.length() > name.length() && raw.charAt(name.length()) != ' ') return -1;
		return name.length();
	}

	protected static String normalize(String value) {
		if (value == null) return "";
		return value.toLowerCase(Locale.ROOT).replace(" ", "").replace("_", "").replace("-", "");
	}
}
