package org.lazywizard.console;

import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.econ.MarketAPI;

/**
 * Compile-only stub matching Console Commands 4.0.9 (lw_Console.jar). Never packaged into the mod jar;
 * build.ps1 uses the real jar instead when Console Commands is installed in the mods folder.
 */
public interface BaseCommand {
	CommandResult runCommand(String args, CommandContext context);

	enum CommandResult {
		SUCCESS, BAD_SYNTAX, WRONG_CONTEXT, ERROR
	}

	enum CommandContext {
		CAMPAIGN_MAP, CAMPAIGN_MARKET, COMBAT_CAMPAIGN, COMBAT_MISSION, COMBAT_SIMULATION, MAIN_MENU;

		public boolean isInCombat() { return false; }
		public boolean isInCampaign() { return false; }
		public boolean isInMarket() { return false; }
		public boolean isInMainMenu() { return false; }
		public boolean isCampaignAccessible() { return false; }
		public SectorEntityToken getEntityInteractedWith() { return null; }
		public MarketAPI getMarket() { return null; }
	}
}
