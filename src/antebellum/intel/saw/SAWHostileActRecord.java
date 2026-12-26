package antebellum.intel.saw;

import java.util.ArrayList;
import java.util.List;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.econ.Industry;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;

/**
 * War-long record of tactical bombardments and raids that already awarded points.
 * A market can be tactically bombarded for points only once. A raid awards points
 * only for an industry that has not already been raided this war. A valuables raid
 * awards points only once per market, and does not use up an industry.
 */
public class SAWHostileActRecord {

	public static final String MEM_BOMBARDED = "$ante_saw_bombardedMarkets";
	public static final String MEM_RAIDED = "$ante_saw_raidedIndustries";
	public static final String VALUABLES = "valuables";

	private SAWHostileActRecord() {
	}

	public static boolean alreadyBombarded(MarketAPI market) {
		return market != null && contains(MEM_BOMBARDED, market.getId());
	}

	public static void markBombarded(MarketAPI market) {
		if (market == null || market.getId() == null) return;
		add(MEM_BOMBARDED, market.getId());
	}

	public static boolean alreadyRaided(MarketAPI market, Industry industry) {
		if (market == null || industry == null || industry.getId() == null) return false;
		return contains(MEM_RAIDED, industryKey(market, industry.getId()));
	}

	public static void markRaided(MarketAPI market, Industry industry) {
		if (market == null || industry == null || industry.getId() == null) return;
		add(MEM_RAIDED, industryKey(market, industry.getId()));
	}

	public static boolean alreadyValuables(MarketAPI market) {
		return market != null && contains(MEM_RAIDED, industryKey(market, VALUABLES));
	}

	public static void markValuables(MarketAPI market) {
		if (market == null || market.getId() == null) return;
		add(MEM_RAIDED, industryKey(market, VALUABLES));
	}

	public static void clear() {
		if (Global.getSector() == null) return;
		MemoryAPI mem = Global.getSector().getMemoryWithoutUpdate();
		mem.unset(MEM_BOMBARDED);
		mem.unset(MEM_RAIDED);
	}

	protected static String industryKey(MarketAPI market, String industryId) {
		String marketId = market.getId() != null ? market.getId() : "";
		return marketId + "|" + industryId;
	}

	protected static boolean contains(String memoryKey, String value) {
		if (value == null || Global.getSector() == null) return false;
		List<String> ids = read(memoryKey);
		return ids.contains(value);
	}

	protected static void add(String memoryKey, String value) {
		if (value == null || Global.getSector() == null) return;
		List<String> ids = read(memoryKey);
		if (ids.contains(value)) return;
		ids.add(value);
		Global.getSector().getMemoryWithoutUpdate().set(memoryKey, ids);
	}

	protected static List<String> read(String memoryKey) {
		List<String> ids = new ArrayList<String>();
		if (Global.getSector() == null) return ids;
		Object raw = Global.getSector().getMemoryWithoutUpdate().get(memoryKey);
		if (!(raw instanceof List)) return ids;
		List<?> existing = (List<?>) raw;
		for (int i = 0; i < existing.size(); i++) {
			if (existing.get(i) != null) ids.add(String.valueOf(existing.get(i)));
		}
		return ids;
	}
}
