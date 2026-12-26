package antebellum.intel.saw;

import com.fs.starfarer.api.EveryFrameScript;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.impl.campaign.econ.RecentUnrest;
import com.fs.starfarer.api.impl.campaign.ids.Conditions;
import com.fs.starfarer.api.impl.campaign.ids.Factions;

import antebellum.AntebellumModPlugin;

/**
 * Keeps the devastation-250 unrest mark on Qaras. Vanilla recent unrest fades by one point
 * every three months; this mark stays at -4 stability and does not change who owns Qaras.
 */
public class SAWQarasUnrestScript implements EveryFrameScript {

	public static final String MARKET_QARAS = "qaras";
	public static final int STABILITY_PENALTY = 4;
	public static final String REASON = "War unrest on Qaras";

	public static final String MEM_DONE = "$ante_saw_qaras_unrest_done";

	protected float checkDays;

	public static void ensure() {
		if (!Global.getSector().getMemoryWithoutUpdate().getBoolean(MEM_DONE)) return;
		applyOrRefresh();
		for (EveryFrameScript script : Global.getSector().getScripts()) {
			if (script instanceof SAWQarasUnrestScript) return;
		}
		Global.getSector().addScript(new SAWQarasUnrestScript());
	}

	public static void applyFromThreshold() {
		if (applyOrRefresh()) {
			Global.getSector().getMemoryWithoutUpdate().set(MEM_DONE, true);
			ensure();
		}
	}

	/** @return true if Qaras still has the unrest mark */
	protected static boolean applyOrRefresh() {
		MarketAPI market = findQaras();
		if (market == null) {
			AntebellumModPlugin.log.warn("Antebellum: Qaras market not found for unrest mark in Yma");
			return false;
		}
		if (market.isPlanetConditionMarketOnly()) return false;
		if (Factions.PIRATES.equals(market.getFactionId())) return false;

		int penalty = RecentUnrest.getPenalty(market);
		if (penalty < STABILITY_PENALTY) {
			RecentUnrest.get(market).add(STABILITY_PENALTY - penalty, REASON);
		} else if (!market.hasCondition(Conditions.RECENT_UNREST)) {
			RecentUnrest.get(market).add(STABILITY_PENALTY, REASON);
		}
		market.reapplyConditions();
		return market.hasCondition(Conditions.RECENT_UNREST)
				&& RecentUnrest.getPenalty(market) >= STABILITY_PENALTY;
	}

	protected static MarketAPI findQaras() {
		MarketAPI market = Global.getSector().getEconomy().getMarket(MARKET_QARAS);
		if (market != null) return market;
		if (Global.getSector().getEntityById(MARKET_QARAS) != null) {
			return Global.getSector().getEntityById(MARKET_QARAS).getMarket();
		}
		return null;
	}

	@Override
	public boolean isDone() {
		return false;
	}

	@Override
	public boolean runWhilePaused() {
		return false;
	}

	@Override
	public void advance(float amount) {
		if (!Global.getSector().getMemoryWithoutUpdate().getBoolean(MEM_DONE)) return;
		checkDays += Global.getSector().getClock().convertToDays(amount);
		if (checkDays < 1f) return;
		checkDays = 0f;
		applyOrRefresh();
	}
}
