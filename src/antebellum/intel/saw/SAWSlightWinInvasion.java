package antebellum.intel.saw;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;
import com.fs.starfarer.api.impl.campaign.ids.Factions;

import antebellum.AntebellumModPlugin;

/**
 * Victory-bar launches for Second AI War slight-win invasions.
 * At 250 Tri-Tachyon has a slight advantage, so Tri-Tachyon invades Raesvelg.
 * At 450 the Hegemony has a slight advantage, so the Hegemony invades Skathi.
 * Each mission launches once per war. A save already past the mark launches it
 * if it has not launched. The temporary ceasefire delays the launch the same way
 * other new combat spawns wait.
 */
public class SAWSlightWinInvasion {

	public static final String MEM_RAESVELG = "$ante_saw_raesvelgSlightWinInvasion";
	public static final String MEM_SKATHI = "$ante_saw_skathiSlightWinInvasion";

	private SAWSlightWinInvasion() {
	}

	public static void clearLaunchFlags() {
		if (Global.getSector() == null) return;
		MemoryAPI mem = Global.getSector().getMemoryWithoutUpdate();
		mem.unset(MEM_RAESVELG);
		mem.unset(MEM_SKATHI);
	}

	/** Called from the balance bar and from load, so a save already past the mark still launches. */
	public static void ensureFromBalance(int progress) {
		if (!SecondAIWar.isActive()) return;
		if (progress <= SAWBalanceIntel.TRITACHYON_ADVANTAGE) {
			launchRaesvelg("balance " + SAWBalanceIntel.TRITACHYON_ADVANTAGE);
		}
		if (progress >= SAWBalanceIntel.HEGEMONY_ADVANTAGE) {
			launchSkathi("balance " + SAWBalanceIntel.HEGEMONY_ADVANTAGE);
		}
	}

	public static String debugRaesvelg() {
		return debugLaunch(true);
	}

	public static String debugSkathi() {
		return debugLaunch(false);
	}

	protected static String debugLaunch(boolean raesvelg) {
		if (!SecondAIWar.isActive()) {
			return "The Second AI War event is not running. Use AnteWarStart first.";
		}
		if (SAWCeasefire.blocksCombatSpawns()) {
			return SAWCeasefire.BLOCK_MESSAGE;
		}
		String result = raesvelg ? SAWInvasionMission.spawnRaesvelg() : SAWInvasionMission.spawnSkathi();
		if (spawned(result)) {
			markLaunched(raesvelg);
			SAWWarBarEvents.noteMissionStarted(raesvelg
					? SAWWarBarEvents.RAESVELG_INVASION : SAWWarBarEvents.SKATHI_INVASION);
			showStartEvent(raesvelg);
			AntebellumModPlugin.log.info("Antebellum: debug spawned slight-win invasion of "
					+ (raesvelg ? "Raesvelg" : "Skathi") + ".");
		}
		return result;
	}

	protected static void launchRaesvelg(String reason) {
		if (alreadyLaunched(true) || SAWWarBarEvents.isOver(SAWWarBarEvents.RAESVELG_INVASION)) return;
		MarketAPI raesvelg = findMarket(SAWInvasionMission.RAESVELG_TARGET);
		if (raesvelg != null && Factions.TRITACHYON.equals(raesvelg.getFactionId())) {
			markLaunched(true);
			SAWWarBarEvents.noteSkipped(SAWWarBarEvents.RAESVELG_INVASION, Factions.TRITACHYON);
			AntebellumModPlugin.log.info("Antebellum: " + reason
					+ " skipped the Raesvelg invasion; Raesvelg is already Tri-Tachyon owned.");
			return;
		}
		String targetId = raesvelg != null ? raesvelg.getId() : SAWInvasionMission.RAESVELG_TARGET;
		if (SAWInvasionMission.isTargetActive(targetId)
				|| SAWInvasionMission.isTargetActive(SAWInvasionMission.RAESVELG_TARGET)) {
			markLaunched(true);
			SAWWarBarEvents.noteMissionStarted(SAWWarBarEvents.RAESVELG_INVASION);
			SAWInvasionStartIntel.showRaesvelg();
			AntebellumModPlugin.log.info("Antebellum: " + reason
					+ " skipped the Raesvelg invasion; an invasion is already active there.");
			return;
		}
		if (SAWCeasefire.blocksCombatSpawns()) {
			AntebellumModPlugin.log.info("Antebellum: " + reason
					+ " delayed the Raesvelg invasion during the ceasefire.");
			return;
		}
		String result = SAWInvasionMission.spawnRaesvelg();
		if (!spawned(result)) {
			AntebellumModPlugin.log.warn("Antebellum: " + reason
					+ " could not launch the Raesvelg invasion: " + result);
			return;
		}
		markLaunched(true);
		SAWWarBarEvents.noteMissionStarted(SAWWarBarEvents.RAESVELG_INVASION);
		SAWInvasionStartIntel.showRaesvelg();
		AntebellumModPlugin.log.info("Antebellum: " + reason + " launched the Tri-Tachyon invasion of Raesvelg.");
	}

	protected static void launchSkathi(String reason) {
		if (alreadyLaunched(false) || SAWWarBarEvents.isOver(SAWWarBarEvents.SKATHI_INVASION)) return;
		MarketAPI skathi = findMarket(SAWInvasionMission.SKATHI_TARGET);
		if (skathi != null && Factions.HEGEMONY.equals(skathi.getFactionId())) {
			markLaunched(false);
			SAWWarBarEvents.noteSkipped(SAWWarBarEvents.SKATHI_INVASION, Factions.HEGEMONY);
			AntebellumModPlugin.log.info("Antebellum: " + reason
					+ " skipped the Skathi invasion; Skathi is already Hegemony owned.");
			return;
		}
		String targetId = skathi != null ? skathi.getId() : SAWInvasionMission.SKATHI_TARGET;
		if (SAWInvasionMission.isTargetActive(targetId)
				|| SAWInvasionMission.isTargetActive(SAWInvasionMission.SKATHI_TARGET)) {
			markLaunched(false);
			SAWWarBarEvents.noteMissionStarted(SAWWarBarEvents.SKATHI_INVASION);
			SAWInvasionStartIntel.showSkathi();
			AntebellumModPlugin.log.info("Antebellum: " + reason
					+ " skipped the Skathi invasion; an invasion is already active there.");
			return;
		}
		if (SAWCeasefire.blocksCombatSpawns()) {
			AntebellumModPlugin.log.info("Antebellum: " + reason
					+ " delayed the Skathi invasion during the ceasefire.");
			return;
		}
		String result = SAWInvasionMission.spawnSkathi();
		if (!spawned(result)) {
			AntebellumModPlugin.log.warn("Antebellum: " + reason
					+ " could not launch the Skathi invasion: " + result);
			return;
		}
		markLaunched(false);
		SAWWarBarEvents.noteMissionStarted(SAWWarBarEvents.SKATHI_INVASION);
		SAWInvasionStartIntel.showSkathi();
		AntebellumModPlugin.log.info("Antebellum: " + reason + " launched the Hegemony invasion of Skathi.");
	}

	protected static void showStartEvent(boolean raesvelg) {
		if (raesvelg) SAWInvasionStartIntel.showRaesvelg();
		else SAWInvasionStartIntel.showSkathi();
	}

	protected static boolean spawned(String result) {
		return result != null && !result.startsWith("Invasion failed")
				&& !result.startsWith("Failed")
				&& !result.contains("The Second AI War")
				&& !result.contains("already active")
				&& !result.contains("already owned")
				&& !result.contains("is missing")
				&& !result.contains("is not owned")
				&& !result.contains("ceasefire");
	}

	protected static boolean alreadyLaunched(boolean raesvelg) {
		if (Global.getSector() == null) return false;
		return Global.getSector().getMemoryWithoutUpdate().getBoolean(raesvelg ? MEM_RAESVELG : MEM_SKATHI);
	}

	protected static void markLaunched(boolean raesvelg) {
		if (Global.getSector() == null) return;
		Global.getSector().getMemoryWithoutUpdate().set(raesvelg ? MEM_RAESVELG : MEM_SKATHI, true);
	}

	protected static MarketAPI findMarket(String key) {
		if (key == null || key.length() == 0) return null;
		if (Global.getSector() == null || Global.getSector().getEconomy() == null) return null;
		return Global.getSector().getEconomy().getMarket(key);
	}
}
