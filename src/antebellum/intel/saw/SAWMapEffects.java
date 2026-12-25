package antebellum.intel.saw;

import antebellum.AntebellumModPlugin;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.impl.campaign.ids.Factions;
import com.fs.starfarer.api.impl.campaign.intel.MessageIntel;
import com.fs.starfarer.api.impl.campaign.intel.events.sd.SDResolution;
import com.fs.starfarer.api.util.Misc;

/**
 * Applies Second AI War map changes at devastation thresholds.
 * Garnir at 100, Donn at 150, and Kanni at 350 become pirate free ports.
 * Hanan Pacha and Killa change at 200. Qaras at 250 gets unrest and a stability penalty,
 * and stays under its current owner. Devastation 300 shows a placeholder dialog that
 * Artemisia Sun is stepping down. Later interest points stay presentation-only.
 */
public class SAWMapEffects {

	public static final String MEM_GARNIR_PIRATES = "$ante_garnir_pirate_flip_done";
	public static final String MEM_DONN_PIRATES = "$ante_donn_pirate_flip_done";
	public static final String MEM_KANNI_PIRATES = "$ante_kanni_pirate_flip_done";

	/** Primary entity / market id for Garnir (Corvus III-A). */
	public static final String MARKET_GARNIR = "corvus_IIIa";
	public static final String MARKET_DONN = "donn";
	public static final String MARKET_KANNI = "kanni";

	public static void applyThresholds(int progressBefore, int progressAfter) {
		if (progressBefore < SAWDevastationThresholds.PLAYTEST_GARNIR_PIRATE_FLIP
				&& progressAfter >= SAWDevastationThresholds.PLAYTEST_GARNIR_PIRATE_FLIP) {
			applyPlaytestGarnirPirateFlip();
		}
		if (progressBefore < SAWDevastationThresholds.DONN_PIRATES
				&& progressAfter >= SAWDevastationThresholds.DONN_PIRATES) {
			applyDonnPirateFlip();
		}
		if (progressBefore < SAWDevastationThresholds.PLAYTEST_HANAN_PACHA_PLANETKILLER
				&& progressAfter >= SAWDevastationThresholds.PLAYTEST_HANAN_PACHA_PLANETKILLER) {
			SAWYmaWarEffects.applyPlaytestHananPachaPlanetKiller();
		}
		if (progressBefore < SAWDevastationThresholds.QARAS_UNREST
				&& progressAfter >= SAWDevastationThresholds.QARAS_UNREST) {
			SAWQarasUnrestScript.applyFromThreshold();
		}
		if (progressBefore < SAWDevastationThresholds.SUN_STEPS_DOWN
				&& progressAfter >= SAWDevastationThresholds.SUN_STEPS_DOWN) {
			SAWSunStepsDownScript.applyFromThreshold();
		}
		if (progressBefore < SAWDevastationThresholds.KANNI_MERCENARIES
				&& progressAfter >= SAWDevastationThresholds.KANNI_MERCENARIES) {
			applyKanniPirateFlip();
		}
	}

	/** A save already past 300 still needs the Sun placeholder dialog if it has not been shown. */
	public static void ensureSunStepsDown(int progress) {
		if (progress >= SAWDevastationThresholds.SUN_STEPS_DOWN) {
			SAWSunStepsDownScript.applyFromThreshold();
		}
	}

	/** A save already past 250 still needs the Qaras unrest mark. */
	public static void ensureQarasUnrest(int progress) {
		if (progress >= SAWDevastationThresholds.QARAS_UNREST) {
			SAWQarasUnrestScript.applyFromThreshold();
		} else {
			SAWQarasUnrestScript.ensure();
		}
	}

	/** A save already past 150 or 350 still needs the pirate flips if they have not been applied. */
	public static void ensurePirateFlips(int progress) {
		if (progress >= SAWDevastationThresholds.GARNIR_PIRATES) {
			applyPlaytestGarnirPirateFlip();
		}
		if (progress >= SAWDevastationThresholds.DONN_PIRATES) {
			applyDonnPirateFlip();
		}
		if (progress >= SAWDevastationThresholds.KANNI_MERCENARIES) {
			applyKanniPirateFlip();
		}
	}

	public static void applyPlaytestGarnirPirateFlip() {
		applyPirateFlip(MARKET_GARNIR, MEM_GARNIR_PIRATES, "Garnir",
				"War chaos on the fringes: the independent miners of Garnir have been swept aside. "
						+ "Brigands now run the moon as a free port, much as they did in later cycles.");
	}

	public static void applyDonnPirateFlip() {
		applyPirateFlip(MARKET_DONN, MEM_DONN_PIRATES, "Donn",
				"War chaos on the fringes: the independent recruiters of Donn have been swept aside. "
						+ "Brigands now run the world as a free port.");
	}

	public static void applyKanniPirateFlip() {
		applyPirateFlip(MARKET_KANNI, MEM_KANNI_PIRATES, "Kanni",
				"War chaos on the fringes: the corporate concession on Kanni has been swept aside. "
						+ "Brigands now run the world as a free port.");
	}

	protected static void applyPirateFlip(String marketId, String memoryKey, String worldName, String message) {
		if (Global.getSector().getMemoryWithoutUpdate().getBoolean(memoryKey)) return;

		MarketAPI market = Global.getSector().getEconomy().getMarket(marketId);
		if (market == null) {
			AntebellumModPlugin.log.warn("Antebellum: " + worldName + " market " + marketId + " not found for pirate flip");
			return;
		}

		SDResolution.changeFaction(market, Factions.PIRATES, null, 0);
		market.setFreePort(true);
		SectorEntityToken entity = market.getPrimaryEntity();
		if (entity != null) {
			entity.setFaction(Factions.PIRATES);
		}

		Global.getSector().getMemoryWithoutUpdate().set(memoryKey, true);

		MessageIntel intel = new MessageIntel();
		intel.addLine(
				message,
				Misc.getNegativeHighlightColor(),
				new String[] {worldName, "free port"},
				Misc.getHighlightColor(),
				Global.getSector().getFaction(Factions.PIRATES).getColor());
		intel.setIcon(Global.getSettings().getSpriteName("events", "sd_devastation"));
		Global.getSector().getIntelManager().addIntel(intel);
	}
}
