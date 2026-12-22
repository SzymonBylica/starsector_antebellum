package antebellum.intel.saw;

/**
 * Devastation point thresholds for war-driven map changes.
 * Final ordering of events is not decided yet; values marked playtest are for in-game testing only.
 */
public class SAWDevastationThresholds {

	/**
	 * Playtest only: flip Garnir to a vanilla-style pirate market when devastation reaches this value.
	 * Not the canonical design threshold (see docs/second-ai-war-design.md).
	 */
	public static final int PLAYTEST_GARNIR_PIRATE_FLIP = 100;

	private SAWDevastationThresholds() {
	}
}