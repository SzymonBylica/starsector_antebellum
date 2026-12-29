package antebellum.intel.saw;

import java.awt.Color;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.econ.EconomyAPI;
import com.fs.starfarer.api.campaign.econ.Industry;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;
import com.fs.starfarer.api.impl.campaign.ids.Factions;
import com.fs.starfarer.api.impl.campaign.ids.Industries;
import com.fs.starfarer.api.util.Misc;

import antebellum.AntebellumModPlugin;

/**
 * Daily war-resource income from planet ownership and named allies.
 * A colony pays the faction that currently owns the planet. After a conquest the
 * income moves with that owner, including on a save that already lost the world.
 * Owned planets that currently pay income lose 50% when the spaceport is disabled,
 * 100% when heavy industry or fuel production is disabled, and 50% for every other
 * disabled industry. Cuts stack and cannot take income below 0.
 * Allied sources pay 0 after a raided supply run until a later run from that source
 * completes its route. A spawn alone does not restore that income.
 */
public class SAWWarResources {

	public static final int CHICOMOZTOC_INCOME = 14;
	public static final int RAESVELG_INCOME = 6;
	public static final int CULANN_INCOME = 10;
	public static final int FUEL_INCOME = 4;
	public static final int COLONY_INCOME = 2;
	public static final int CHURCH_CAPITAL_INCOME = 2;
	public static final int KAZERON_INCOME = 6;
	public static final int MAZALOT_INCOME = 3;
	public static final int FIKENHILD_INCOME = 3;
	/** Tri-Tachyon opening bonus. Lasts about half a year from war start. */
	public static final int WELL_PREPARED_INCOME = 8;
	public static final float WELL_PREPARED_DAYS = 182f;
	public static final String WELL_PREPARED_ID = "well_prepared";
	public static final String WELL_PREPARED_LABEL = "Well prepared";
	public static final String MEM_WAR_START = "$ante_saw_warStartTimestamp";

	public static final String MARKET_CHICOMOZTOC = "chicomoztoc";
	public static final String MARKET_RAESVELG = "raesvelg";
	public static final String MARKET_CULANN = "culann";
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

	public static final String MEM_ALLY_OFF_PREFIX = "$ante_saw_allyIncomeOff_";
	public static final String MEM_PLANET_INCOME_PREFIX = "$ante_saw_planetIncome_";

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
			if (!factionId.equals(currentOwnerId(market))) continue;
			int max = ownedMarketIncome(market);
			if (max <= 0) continue;
			sources.add(source(market.getId(), market.getName(), currentPlanetIncome(market, max), max));
		}

		addAllySources(factionId, sources);
		addWellPrepared(factionId, sources);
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

	/** Partial income, such as 1/2, is orange. Fully cut income, such as 0/2, is red. */
	public static final Color DISRUPTED_ORANGE = new Color(255, 140, 0);

	public static Color colorFor(int current, int max) {
		if (max <= 0 || current <= 0) return Misc.getNegativeHighlightColor();
		if (current < max) return DISRUPTED_ORANGE;
		return Misc.getPositiveHighlightColor();
	}

	/**
	 * Logs when an owned planet's current income changes because of industry cuts.
	 * The first observation after a new war or an older save is stored without a log line.
	 */
	public static void noteIncomeChanges() {
		if (Global.getSector() == null || !SecondAIWar.isActive()) return;
		noteFactionIncomeChanges(Factions.HEGEMONY);
		noteFactionIncomeChanges(Factions.TRITACHYON);
	}

	public static void disableAllyIncome(String sourceId) {
		if (sourceId == null || Global.getSector() == null) return;
		if (isAllyIncomeOff(sourceId)) return;
		memory().set(allyOffKey(sourceId), true);
		AntebellumModPlugin.log.info("Antebellum: war-resource income off for " + allyLabel(sourceId) + ".");
	}

	public static void enableAllyIncome(String sourceId) {
		if (sourceId == null || Global.getSector() == null) return;
		if (!isAllyIncomeOff(sourceId)) return;
		memory().unset(allyOffKey(sourceId));
		AntebellumModPlugin.log.info("Antebellum: war-resource income on for " + allyLabel(sourceId) + ".");
	}

	public static boolean isAllyIncomeOff(String sourceId) {
		if (sourceId == null || Global.getSector() == null) return false;
		return memory().getBoolean(allyOffKey(sourceId));
	}

	public static void markWarStart() {
		if (Global.getSector() == null || Global.getSector().getClock() == null) return;
		memory().set(MEM_WAR_START, Global.getSector().getClock().getTimestamp());
	}

	/** An older war save with no start time begins the half-year bonus from this load. */
	public static void ensureWarStartTimestamp() {
		if (Global.getSector() == null || !SecondAIWar.isActive()) return;
		if (memory().contains(MEM_WAR_START)) return;
		markWarStart();
	}

	public static boolean wellPreparedActive() {
		if (Global.getSector() == null || Global.getSector().getClock() == null) return false;
		if (!SecondAIWar.isActive()) return false;
		if (!memory().contains(MEM_WAR_START)) return false;
		long started = memory().getLong(MEM_WAR_START);
		return Global.getSector().getClock().getElapsedDaysSince(started) < WELL_PREPARED_DAYS;
	}

	/** A new war starts with every allied source paying its full amount. */
	public static void clearCutState() {
		if (Global.getSector() == null) return;
		MemoryAPI mem = memory();
		String[] allies = {
				MARKET_GILEAD, MARKET_KAZERON, MARKET_MAZALOT, MARKET_FIKENHILD
		};
		for (int i = 0; i < allies.length; i++) {
			mem.unset(allyOffKey(allies[i]));
		}
		if (Global.getSector().getEconomy() == null) return;
		for (MarketAPI market : Global.getSector().getEconomy().getMarketsCopy()) {
			if (market == null || market.getId() == null) continue;
			mem.unset(planetIncomeKey(market.getId()));
		}
	}

	protected static Source source(String id, String label, int current, int max) {
		if (current < 0) current = 0;
		if (current > max) current = max;
		return new Source(id, label, current, max);
	}

	protected static int ownedMarketIncome(MarketAPI market) {
		if (isNamedMarket(market, MARKET_CHICOMOZTOC)) return CHICOMOZTOC_INCOME;
		if (isNamedMarket(market, MARKET_RAESVELG)) return RAESVELG_INCOME;
		if (isNamedMarket(market, MARKET_CULANN)) return CULANN_INCOME;
		if (market.hasIndustry(Industries.FUELPROD)) return FUEL_INCOME;
		if (isZeroIncomeColony(market)) return 0;
		if (hasMilitaryBase(market)) return 0;
		return COLONY_INCOME;
	}

	/**
	 * Remaining income after stacked cuts. Disabled means disrupted or otherwise not functional.
	 * A missing spaceport counts as disabled. Heavy industry includes Orbital Works.
	 */
	protected static int currentPlanetIncome(MarketAPI market, int max) {
		if (market == null || max <= 0) return 0;
		int cutPercent = 0;
		if (spaceportDisabled(market)) cutPercent += 50;
		if (heavyOrFuelDisabled(market)) cutPercent += 100;
		cutPercent += 50 * otherDisabledIndustryCount(market);
		int remaining = 100 - cutPercent;
		if (remaining <= 0) return 0;
		return max * remaining / 100;
	}

	protected static boolean spaceportDisabled(MarketAPI market) {
		Industry port = findPort(market);
		if (port == null) return true;
		return industryDisabled(port);
	}

	protected static boolean heavyOrFuelDisabled(MarketAPI market) {
		boolean sawHeavyOrFuel = false;
		List<Industry> industries = market.getIndustries();
		if (industries != null) {
			for (int i = 0; i < industries.size(); i++) {
				Industry industry = industries.get(i);
				if (!isHeavyOrFuel(industry)) continue;
				sawHeavyOrFuel = true;
				if (industryDisabled(industry)) return true;
			}
		}
		if (!sawHeavyOrFuel && market.hasIndustry(Industries.FUELPROD)) {
			return industryDisabled(market.getIndustry(Industries.FUELPROD));
		}
		return false;
	}

	protected static int otherDisabledIndustryCount(MarketAPI market) {
		int count = 0;
		List<Industry> industries = market.getIndustries();
		if (industries == null) return 0;
		for (int i = 0; i < industries.size(); i++) {
			Industry industry = industries.get(i);
			if (industry == null || industry.isHidden()) continue;
			if (isPort(industry) || isHeavyOrFuel(industry)) continue;
			if (industryDisabled(industry)) count++;
		}
		return count;
	}

	protected static boolean industryDisabled(Industry industry) {
		if (industry == null) return true;
		return industry.isDisrupted() || !industry.isFunctional();
	}

	protected static Industry findPort(MarketAPI market) {
		if (market.hasIndustry(Industries.SPACEPORT)) return market.getIndustry(Industries.SPACEPORT);
		if (market.hasIndustry(Industries.MEGAPORT)) return market.getIndustry(Industries.MEGAPORT);
		List<Industry> industries = market.getIndustries();
		if (industries == null) return null;
		for (int i = 0; i < industries.size(); i++) {
			Industry industry = industries.get(i);
			if (isPort(industry)) return industry;
		}
		return null;
	}

	protected static boolean isPort(Industry industry) {
		if (industry == null) return false;
		if (Industries.SPACEPORT.equals(industry.getId()) || Industries.MEGAPORT.equals(industry.getId())) return true;
		return industry.getSpec() != null && industry.getSpec().hasTag(Industries.TAG_SPACEPORT);
	}

	protected static boolean isHeavyOrFuel(Industry industry) {
		if (industry == null) return false;
		String id = industry.getId();
		if (Industries.HEAVYINDUSTRY.equals(id) || Industries.ORBITALWORKS.equals(id)
				|| Industries.FUELPROD.equals(id)) {
			return true;
		}
		return industry.getSpec() != null && industry.getSpec().hasTag(Industries.TAG_HEAVYINDUSTRY);
	}

	protected static void noteFactionIncomeChanges(String factionId) {
		List<Source> sources = sourcesFor(factionId);
		MemoryAPI mem = memory();
		for (int i = 0; i < sources.size(); i++) {
			Source source = sources.get(i);
			if (source == null || source.id == null) continue;
			if (isAllySource(source.id) || WELL_PREPARED_ID.equals(source.id)) continue;
			String key = planetIncomeKey(source.id);
			if (!mem.contains(key)) {
				mem.set(key, source.current);
				continue;
			}
			int previous = mem.getInt(key);
			if (previous == source.current) continue;
			mem.set(key, source.current);
			String name = source.label != null ? source.label : SAWLog.marketName(source.id);
			AntebellumModPlugin.log.info("Antebellum: war-resource income for " + name
					+ " changed from " + previous + " to " + source.current + "/" + source.max + ".");
		}
	}

	protected static boolean isAllySource(String sourceId) {
		return MARKET_GILEAD.equals(sourceId) || MARKET_KAZERON.equals(sourceId)
				|| MARKET_MAZALOT.equals(sourceId) || MARKET_FIKENHILD.equals(sourceId);
	}

	protected static String allyLabel(String sourceId) {
		if (MARKET_GILEAD.equals(sourceId)) return "Gilead (Luddic Church)";
		if (MARKET_KAZERON.equals(sourceId)) return "Kazeron (Persean League)";
		if (MARKET_MAZALOT.equals(sourceId)) return "Mazalot (Persean League)";
		if (MARKET_FIKENHILD.equals(sourceId)) return "Fikenhild (Persean League)";
		return SAWLog.marketName(sourceId);
	}

	protected static String allyOffKey(String sourceId) {
		return MEM_ALLY_OFF_PREFIX + sourceId;
	}

	protected static String planetIncomeKey(String marketId) {
		return MEM_PLANET_INCOME_PREFIX + marketId;
	}

	protected static MemoryAPI memory() {
		return Global.getSector().getMemoryWithoutUpdate();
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

	protected static void addWellPrepared(String factionId, List<Source> sources) {
		if (!Factions.TRITACHYON.equals(factionId)) return;
		if (!wellPreparedActive()) return;
		sources.add(source(WELL_PREPARED_ID, WELL_PREPARED_LABEL, WELL_PREPARED_INCOME, WELL_PREPARED_INCOME));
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
		if (!allyFactionId.equals(currentOwnerId(market))) return;
		int current = isAllyIncomeOff(marketId) ? 0 : max;
		sources.add(source(marketId, label, current, max));
	}

	protected static boolean isLiveColony(MarketAPI market) {
		if (market == null) return false;
		if (!market.isInEconomy()) return false;
		if (market.isPlanetConditionMarketOnly()) return false;
		return market.getSize() >= 3;
	}

	/**
	 * Current owner of the colony. The planet or station faction is the owner the
	 * campaign map shows after a conquest. The market faction is the fallback when
	 * that entity has no faction.
	 */
	protected static String currentOwnerId(MarketAPI market) {
		if (market == null) return null;
		SectorEntityToken entity = market.getPrimaryEntity();
		if (entity != null && entity.getFaction() != null) {
			String entityFactionId = entity.getFaction().getId();
			if (entityFactionId != null && entityFactionId.length() > 0) return entityFactionId;
		}
		if (market.getFaction() != null && market.getFaction().getId() != null) {
			return market.getFaction().getId();
		}
		return market.getFactionId();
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
