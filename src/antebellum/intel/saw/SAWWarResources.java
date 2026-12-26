package antebellum.intel.saw;

import java.awt.Color;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.econ.EconomyAPI;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.impl.campaign.ids.Factions;
import com.fs.starfarer.api.impl.campaign.ids.Industries;
import com.fs.starfarer.api.util.Misc;

/**
 * Static daily war-resource income from planet ownership.
 * Amounts stay fixed until sabotage is added. Each source already carries current and max,
 * and current is equal to max for now.
 */
public class SAWWarResources {

	public static final int CHICOMOZTOC_INCOME = 12;
	public static final int RAESVELG_INCOME = 6;
	public static final int FUEL_INCOME = 4;
	public static final int COLONY_INCOME = 2;
	public static final int CHURCH_CAPITAL_INCOME = 2;
	public static final int KAZERON_INCOME = 6;
	public static final int MAZALOT_INCOME = 3;
	public static final int FIKENHILD_INCOME = 3;

	public static final String MARKET_CHICOMOZTOC = "chicomoztoc";
	public static final String MARKET_RAESVELG = "raesvelg";
	public static final String MARKET_GILEAD = "gilead";
	public static final String MARKET_KAZERON = "kazeron";
	public static final String MARKET_MAZALOT = "mazalot";
	public static final String MARKET_FIKENHILD = "fikenhild";
	/** Yama, Naraka. Display name Yama. */
	public static final String MARKET_YAMA = "yama";
	/**
	 * Ancyra, Galatia. Vanilla economy id is {@code ancyra_market}; the planet entity is {@code ancyra}.
	 * Display name Ancyra.
	 */
	public static final String MARKET_ANCYRA = "ancyra_market";
	public static final String ENTITY_ANCYRA = "ancyra";
	/** Tigra City, Samarra station. Display name Tigra City. */
	public static final String MARKET_TIGRA_CITY = "tigra_city";
	/** Qaras, Yma. Antebellum Hegemony colony. Display name Qaras. */
	public static final String MARKET_QARAS = "qaras";

	private SAWWarResources() {
	}

	public static class Source {
		public final String id;
		public final String label;
		public final int current;
		public final int max;

		public Source(String id, String label, int current, int max) {
			this.id = id;
			this.label = label;
			this.current = current;
			this.max = max;
		}

		public String currentMaxText() {
			return current + "/" + max;
		}

		public Color valueColor() {
			return colorFor(current, max);
		}
	}

	public static List<Source> sourcesFor(String factionId) {
		List<Source> sources = new ArrayList<Source>();
		if (factionId == null || Global.getSector() == null) return sources;
		EconomyAPI economy = Global.getSector().getEconomy();
		if (economy == null) return sources;

		for (MarketAPI market : economy.getMarketsCopy()) {
			if (!isLiveColony(market)) continue;
			if (!factionId.equals(market.getFactionId())) continue;
			int max = ownedMarketIncome(market);
			if (max <= 0) continue;
			sources.add(source(market.getId(), market.getName(), max));
		}

		addAllySources(factionId, sources);
		Collections.sort(sources, SOURCE_ORDER);
		return sources;
	}

	public static int dailyIncome(String factionId) {
		int total = 0;
		for (Source source : sourcesFor(factionId)) {
			total += source.current;
		}
		return total;
	}

	public static int dailyMax(String factionId) {
		int total = 0;
		for (Source source : sourcesFor(factionId)) {
			total += source.max;
		}
		return total;
	}

	public static Color colorFor(int current, int max) {
		if (max <= 0 || current <= 0) return Misc.getNegativeHighlightColor();
		if (current < max) return Misc.getHighlightColor();
		return Misc.getPositiveHighlightColor();
	}

	protected static Source source(String id, String label, int max) {
		// Sabotage will lower current later. For now every source is at its maximum.
		return new Source(id, label, max, max);
	}

	protected static int ownedMarketIncome(MarketAPI market) {
		if (isNamedMarket(market, MARKET_CHICOMOZTOC)) return CHICOMOZTOC_INCOME;
		if (isNamedMarket(market, MARKET_RAESVELG)) return RAESVELG_INCOME;
		if (market.hasIndustry(Industries.FUELPROD)) return FUEL_INCOME;
		if (isZeroIncomeColony(market)) return 0;
		if (hasMilitaryBase(market)) return 0;
		return COLONY_INCOME;
	}

	/**
	 * Ordinary Hegemony colonies that no longer pay the +2 colony amount.
	 * Eventide still pays {@link #COLONY_INCOME}.
	 */
	protected static boolean isZeroIncomeColony(MarketAPI market) {
		if (isNamedMarket(market, MARKET_YAMA)) return true;
		if (isNamedMarket(market, MARKET_ANCYRA) || isNamedMarket(market, ENTITY_ANCYRA)) return true;
		if (isNamedMarket(market, MARKET_TIGRA_CITY)) return true;
		if (isNamedMarket(market, MARKET_QARAS)) return true;
		String name = market.getName();
		if (name == null) return false;
		return "Yama".equalsIgnoreCase(name)
				|| "Ancyra".equalsIgnoreCase(name)
				|| "Tigra City".equalsIgnoreCase(name)
				|| "Qaras".equalsIgnoreCase(name);
	}

	protected static boolean isNamedMarket(MarketAPI market, String id) {
		if (market.getId() != null && id.equals(market.getId())) return true;
		return market.getPrimaryEntity() != null && id.equals(market.getPrimaryEntity().getId());
	}

	protected static boolean hasMilitaryBase(MarketAPI market) {
		return market.hasIndustry(Industries.MILITARYBASE) || market.hasIndustry(Industries.HIGHCOMMAND);
	}

	protected static void addAllySources(String factionId, List<Source> sources) {
		if (Factions.HEGEMONY.equals(factionId)) {
			addAllySource(sources, MARKET_GILEAD, Factions.LUDDIC_CHURCH, "Gilead (Luddic Church)",
					CHURCH_CAPITAL_INCOME);
		} else if (Factions.TRITACHYON.equals(factionId)) {
			addAllySource(sources, MARKET_KAZERON, Factions.PERSEAN, "Kazeron (Persean League)", KAZERON_INCOME);
			addAllySource(sources, MARKET_MAZALOT, Factions.PERSEAN, "Mazalot (Persean League)", MAZALOT_INCOME);
			addAllySource(sources, MARKET_FIKENHILD, Factions.PERSEAN, "Fikenhild (Persean League)", FIKENHILD_INCOME);
		}
	}

	protected static void addAllySource(List<Source> sources, String marketId, String allyFactionId,
			String label, int max) {
		MarketAPI market = findMarket(marketId);
		if (!isLiveColony(market)) return;
		if (!allyFactionId.equals(market.getFactionId())) return;
		sources.add(source(marketId, label, max));
	}

	protected static boolean isLiveColony(MarketAPI market) {
		if (market == null) return false;
		if (!market.isInEconomy()) return false;
		if (market.isPlanetConditionMarketOnly()) return false;
		return market.getSize() >= 3;
	}

	protected static MarketAPI findMarket(String key) {
		if (key == null || Global.getSector() == null) return null;
		if (Global.getSector().getEconomy() != null) {
			MarketAPI market = Global.getSector().getEconomy().getMarket(key);
			if (market != null) return market;
		}
		if (Global.getSector().getEntityById(key) != null) {
			return Global.getSector().getEntityById(key).getMarket();
		}
		return null;
	}

	protected static final Comparator<Source> SOURCE_ORDER = new Comparator<Source>() {
		@Override
		public int compare(Source a, Source b) {
			if (a.max != b.max) return b.max - a.max;
			String left = a.label == null ? "" : a.label;
			String right = b.label == null ? "" : b.label;
			return left.compareToIgnoreCase(right);
		}
	};
}
