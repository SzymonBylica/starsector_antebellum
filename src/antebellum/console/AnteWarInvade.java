package antebellum.console;

import org.lazywizard.console.Console;

import antebellum.intel.saw.SAWInvasionMission;
import antebellum.intel.saw.SAWSlightWinInvasion;

/**
 * AnteWarInvade: spawn a debug invasion. Options are named after the target planet.
 * Empty args or tibicena spawn the pirate invasion of Tibicena.
 * ragnar spawns the Tri-Tachyon invasion of Ragnar Complex.
 * eochu spawns the Hegemony pacification of Eochu Bres.
 * chicomoztoc spawns the Tri-Tachyon strike on Chicomoztoc.
 * culann spawns the Hegemony strike on Culann.
 * raesvelg spawns the Tri-Tachyon slight-win invasion of Raesvelg.
 * skathi spawns the Hegemony slight-win invasion of Skathi. There is no cooldown.
 * Hidden aliases: pirates, aztlan, hybrasil.
 */
public class AnteWarInvade extends AnteWarCommand {

	@Override
	protected CommandResult run(String args) {
		CommandResult inactive = requireActive();
		if (inactive != null) return inactive;

		String trimmed = args == null ? "" : args.trim();
		if ("list".equalsIgnoreCase(trimmed) || "help".equalsIgnoreCase(trimmed)) {
			Console.showMessage("AnteWarInvade [tibicena|ragnar|eochu|chicomoztoc|culann|raesvelg|skathi]. " + SAWInvasionMission.describeOptions());
			return CommandResult.SUCCESS;
		}

		String result;
		if (trimmed.isEmpty() || "tibicena".equalsIgnoreCase(trimmed)
				|| "pirates".equalsIgnoreCase(trimmed) || "debug".equalsIgnoreCase(trimmed)) {
			result = SAWInvasionMission.spawnDebug();
		} else if ("ragnar".equalsIgnoreCase(trimmed) || "ragnar_complex".equalsIgnoreCase(trimmed)
				|| "tt".equalsIgnoreCase(trimmed) || "tritachyon".equalsIgnoreCase(trimmed)) {
			result = SAWInvasionMission.spawnRagnar();
		} else if ("eochu".equalsIgnoreCase(trimmed) || "eochu_bres".equalsIgnoreCase(trimmed)
				|| "bres".equalsIgnoreCase(trimmed) || "hegemony".equalsIgnoreCase(trimmed)
				|| "heg".equalsIgnoreCase(trimmed)) {
			result = SAWInvasionMission.spawnEochu();
		} else if ("chicomoztoc".equalsIgnoreCase(trimmed) || "chico".equalsIgnoreCase(trimmed)
				|| "aztlan".equalsIgnoreCase(trimmed) || "capital".equalsIgnoreCase(trimmed)
				|| "nuke".equalsIgnoreCase(trimmed)) {
			result = SAWInvasionMission.spawnAztlan();
		} else if ("culann".equalsIgnoreCase(trimmed) || "hybrasil".equalsIgnoreCase(trimmed)) {
			result = SAWInvasionMission.spawnCulann();
		} else if ("raesvelg".equalsIgnoreCase(trimmed)) {
			result = SAWSlightWinInvasion.debugRaesvelg();
		} else if ("skathi".equalsIgnoreCase(trimmed)) {
			result = SAWSlightWinInvasion.debugSkathi();
		} else {
			Console.showMessage("AnteWarInvade accepts tibicena, ragnar, eochu, chicomoztoc, culann, raesvelg, or skathi. "
					+ SAWInvasionMission.describeOptions());
			return CommandResult.BAD_SYNTAX;
		}

		Console.showMessage(result);
		if (result != null && (result.contains("failed at") || result.startsWith("Failed")
				|| result.contains("The Second AI War") || result.contains("already active")
				|| result.contains("already owned") || result.contains("is missing")
				|| result.contains("is not owned") || result.contains("ceasefire"))) {
			return CommandResult.ERROR;
		}
		return CommandResult.SUCCESS;
	}
}
