package antebellum.intel.saw;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;
import com.fs.starfarer.api.impl.campaign.ids.Factions;

import antebellum.AntebellumModPlugin;

/**
 * Victory-bar launches for Second AI War strategic bombing.
 * At 550 the Hegemony is ahead, so Tri-Tachyon bombs Nachiketa.
 * At 150 Tri-Tachyon is ahead, so the Hegemony bombs Eochu Bres.
 * Each mission launches once per war. A save already past the mark launches it
 * if it has not launched. The temporary ceasefire delays the launch the same way
 * other new combat spawns wait.
 */
public class SAWStrategicBombing {

	public static final String MEM_NACHIKETA = "$ante_saw_nachiketaStrategicBombing";
	public static final String MEM_EOCHU = "$ante_saw_eochuStrategicBombing";

	private SAWStrategicBombing() {
	}

	public static void clearLaunchFlags() {
		if (Global.getSector() == null) return;
		MemoryAPI mem = Global.getSector().getMemoryWithoutUpdate();
		mem.unset(MEM_NACHIKETA);
		mem.unset(MEM_EOCHU);
		SAWEochuMirrorBombingScript.clear();
	}

	/** Called from the balance bar and from load, so a save already past the mark still launches. */
	public static void ensureFromBalance(int progress) {
		if (!SecondAIWar.isActive()) return;
		if (progress >= SAWBalanceIntel.NACHIKETA_STRATEGIC_BOMBING) {
			launchNachiketa("balance " + SAWBalanceIntel.NACHIKETA_STRATEGIC_BOMBING);
		}
		if (progress <= SAWBalanceIntel.EOCHU_STRATEGIC_BOMBING) {
			launchEochu("balance " + SAWBalanceIntel.EOCHU_STRATEGIC_BOMBING);
		}
	}

	public static String debugNachiketa() {
		return debugLaunch(true);
	}

	public static String debugEochu() {
		return debugLaunch(false);
	}

	protected static String debugLaunch(boolean nachiketa) {
		if (!SecondAIWar.isActive()) {
			return "The Second AI War event is not running. Use AnteWarStart first.";
		}
		if (SAWCeasefire.blocksCombatSpawns()) {
			return SAWCeasefire.BLOCK_MESSAGE;
		}
		String result = nachiketa ? SAWInvasionMission.spawnNachiketaBombing() : SAWInvasionMission.spawnEochuBombing();
		if (spawned(result)) {
			markLaunched(nachiketa);
			SAWWarBarEvents.noteMissionStarted(nachiketa
					? SAWWarBarEvents.NACHIKETA_BOMBING : SAWWarBarEvents.EOCHU_BOMBING);
			SAWWarEventSound.play();
			AntebellumModPlugin.log.info("Antebellum: debug spawned strategic bombing of "
					+ (nachiketa ? "Nachiketa" : "Eochu Bres") + ".");
		}
		return result;
	}

	protected static void launchNachiketa(String reason) {
		if (alreadyLaunched(true) || SAWWarBarEvents.isOver(SAWWarBarEvents.NACHIKETA_BOMBING)) return;
		if (SAWStrategicBombingEffects.nachiketaAlreadyLost()) {
			markLaunched(true);
			SAWWarBarEvents.noteSkipped(SAWWarBarEvents.NACHIKETA_BOMBING, Factions.TRITACHYON);
			AntebellumModPlugin.log.info("Antebellum: " + reason
					+ " skipped strategic bombing of Nachiketa; Nachiketa is already decivilized.");
			return;
		}
		if (SAWInvasionMission.isTargetActive(SAWStrategicBombingEffects.MARKET_NACHIKETA)) {
			markLaunched(true);
			SAWWarBarEvents.noteMissionStarted(SAWWarBarEvents.NACHIKETA_BOMBING);
			AntebellumModPlugin.log.info("Antebellum: " + reason
					+ " skipped strategic bombing of Nachiketa; a mission is already active there.");
			return;
		}
		if (SAWCeasefire.blocksCombatSpawns()) {
			AntebellumModPlugin.log.info("Antebellum: " + reason
					+ " delayed strategic bombing of Nachiketa during the ceasefire.");
			return;
		}
		String result = SAWInvasionMission.spawnNachiketaBombing();
		if (!spawned(result)) {
			AntebellumModPlugin.log.warn("Antebellum: " + reason
					+ " could not launch strategic bombing of Nachiketa: " + result);
			return;
		}
		markLaunched(true);
		SAWWarBarEvents.noteMissionStarted(SAWWarBarEvents.NACHIKETA_BOMBING);
		SAWWarEventSound.play();
		AntebellumModPlugin.log.info("Antebellum: " + reason + " launched strategic bombing of Nachiketa.");
	}

	protected static void launchEochu(String reason) {
		if (alreadyLaunched(false) || SAWWarBarEvents.isOver(SAWWarBarEvents.EOCHU_BOMBING)) return;
		if (SAWStrategicBombingEffects.eochuAlreadyLost()) {
			markLaunched(false);
			SAWWarBarEvents.noteSkipped(SAWWarBarEvents.EOCHU_BOMBING, Factions.HEGEMONY);
			AntebellumModPlugin.log.info("Antebellum: " + reason
					+ " skipped strategic bombing of Eochu Bres; Eochu Bres is already decivilized.");
			return;
		}
		if (SAWInvasionMission.isTargetActive(SAWStrategicBombingEffects.MARKET_EOCHU)) {
			markLaunched(false);
			SAWWarBarEvents.noteMissionStarted(SAWWarBarEvents.EOCHU_BOMBING);
			AntebellumModPlugin.log.info("Antebellum: " + reason
					+ " skipped strategic bombing of Eochu Bres; a mission is already active there.");
			return;
		}
		if (SAWCeasefire.blocksCombatSpawns()) {
			AntebellumModPlugin.log.info("Antebellum: " + reason
					+ " delayed strategic bombing of Eochu Bres during the ceasefire.");
			return;
		}
		String result = SAWInvasionMission.spawnEochuBombing();
		if (!spawned(result)) {
			AntebellumModPlugin.log.warn("Antebellum: " + reason
					+ " could not launch strategic bombing of Eochu Bres: " + result);
			return;
		}
		markLaunched(false);
		SAWWarBarEvents.noteMissionStarted(SAWWarBarEvents.EOCHU_BOMBING);
		SAWWarEventSound.play();
		AntebellumModPlugin.log.info("Antebellum: " + reason + " launched strategic bombing of Eochu Bres.");
	}

	protected static boolean spawned(String result) {
		return result != null && !result.startsWith("Strategic bombing failed")
				&& !result.startsWith("Invasion failed")
				&& !result.startsWith("Failed")
				&& !result.contains("The Second AI War")
				&& !result.contains("already active")
				&& !result.contains("is missing")
				&& !result.contains("is not owned")
				&& !result.contains("already decivilized")
				&& !result.contains("ceasefire");
	}

	protected static boolean alreadyLaunched(boolean nachiketa) {
		if (Global.getSector() == null) return false;
		return Global.getSector().getMemoryWithoutUpdate().getBoolean(nachiketa ? MEM_NACHIKETA : MEM_EOCHU);
	}

	protected static void markLaunched(boolean nachiketa) {
		if (Global.getSector() == null) return;
		Global.getSector().getMemoryWithoutUpdate().set(nachiketa ? MEM_NACHIKETA : MEM_EOCHU, true);
	}
}
