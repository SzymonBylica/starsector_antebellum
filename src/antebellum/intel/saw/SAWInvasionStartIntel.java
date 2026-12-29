package antebellum.intel.saw;

import java.util.Set;

import java.awt.Color;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.FactionAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.comm.IntelInfoPlugin;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.impl.campaign.ids.Tags;
import com.fs.starfarer.api.impl.campaign.intel.BaseIntelPlugin;
import com.fs.starfarer.api.ui.Alignment;
import com.fs.starfarer.api.ui.SectorMapAPI;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;

import antebellum.AntebellumModPlugin;

/**
 * Separate start intel for a slight-win invasion. Modeled on the vanilla Luddic Path
 * colony-crisis attack: the main Hostile Activity event stays, and the attack itself
 * is a GenericRaidFGI intel with the faction crest, faction logo, and colony-threat sound.
 * The Second AI War intel stays while this event is showing.
 */
public class SAWInvasionStartIntel extends BaseIntelPlugin {

	public static final String KEY_RAESVELG = "$ante_saw_raesvelgInvasionStartIntel";
	public static final String KEY_SKATHI = "$ante_saw_skathiInvasionStartIntel";

	protected String targetId;
	protected String sourceId;
	protected String attackerFactionId;
	protected String defenderFactionId;

	public SAWInvasionStartIntel(String targetId, String sourceId, String attackerFactionId,
			String defenderFactionId) {
		this.targetId = targetId;
		this.sourceId = sourceId;
		this.attackerFactionId = attackerFactionId;
		this.defenderFactionId = defenderFactionId;
	}

	public static void showRaesvelg() {
		show(SAWInvasionMission.RAESVELG_TARGET, SAWInvasionMission.RAESVELG_SOURCE,
				SAWInvasionMission.RAESVELG_FACTION, KEY_RAESVELG);
	}

	public static void showSkathi() {
		show(SAWInvasionMission.SKATHI_TARGET, SAWInvasionMission.SKATHI_SOURCE,
				SAWInvasionMission.SKATHI_FACTION, KEY_SKATHI);
	}

	/** Load path: a save already in one of these invasions still gets the start intel. */
	public static void ensureForActiveWar() {
		if (!SecondAIWar.isActive() || Global.getSector() == null) return;
		if (SAWInvasionMission.isTargetActive(SAWInvasionMission.RAESVELG_TARGET)) showRaesvelg();
		if (SAWInvasionMission.isTargetActive(SAWInvasionMission.SKATHI_TARGET)) showSkathi();
		endIfIdle(SAWInvasionMission.RAESVELG_TARGET);
		endIfIdle(SAWInvasionMission.SKATHI_TARGET);
	}

	public static void clear() {
		endIntel(KEY_RAESVELG, true);
		endIntel(KEY_SKATHI, true);
		if (Global.getSector() == null) return;
		Global.getSector().getMemoryWithoutUpdate().unset(KEY_RAESVELG);
		Global.getSector().getMemoryWithoutUpdate().unset(KEY_SKATHI);
	}

	protected static void show(String targetId, String sourceId, String attackerFactionId, String key) {
		if (Global.getSector() == null || Global.getSector().getIntelManager() == null) return;
		if (get(key) != null) return;
		MarketAPI target = findMarket(targetId);
		String defenderId = target != null ? target.getFactionId() : null;
		SAWInvasionStartIntel intel = new SAWInvasionStartIntel(targetId, sourceId, attackerFactionId, defenderId);
		intel.setImportant(Boolean.TRUE);
		Global.getSector().getMemoryWithoutUpdate().set(key, intel);
		Global.getSector().getIntelManager().addIntel(intel);
		AntebellumModPlugin.log.info("Antebellum: showed the " + intel.targetName()
				+ " invasion start event. The Second AI War intel stays.");
	}

	protected static SAWInvasionStartIntel get(String key) {
		if (Global.getSector() == null) return null;
		Object raw = Global.getSector().getMemoryWithoutUpdate().get(key);
		if (raw instanceof SAWInvasionStartIntel) {
			SAWInvasionStartIntel intel = (SAWInvasionStartIntel) raw;
			if (!intel.isEnded()) return intel;
		}
		if (Global.getSector().getIntelManager() == null) return null;
		for (IntelInfoPlugin listed : Global.getSector().getIntelManager().getIntel(SAWInvasionStartIntel.class)) {
			SAWInvasionStartIntel intel = (SAWInvasionStartIntel) listed;
			if (intel.isEnded() || intel.isEnding()) continue;
			if (key.equals(intel.memoryKey())) return intel;
		}
		return null;
	}

	protected static void endIfIdle(String targetId) {
		if (SAWInvasionMission.isTargetActive(targetId)) return;
		endIntel(keyFor(targetId), false);
	}

	protected static void endIntel(String key, boolean immediately) {
		SAWInvasionStartIntel intel = get(key);
		if (intel == null) return;
		if (immediately) intel.endImmediately();
		else if (!intel.isEnding() && !intel.isEnded()) intel.endAfterDelay();
	}

	protected static String keyFor(String targetId) {
		if (SAWInvasionMission.SKATHI_TARGET.equals(targetId)) return KEY_SKATHI;
		return KEY_RAESVELG;
	}

	protected String memoryKey() {
		return keyFor(targetId);
	}

	@Override
	protected void advanceImpl(float amount) {
		if (!SecondAIWar.isActive()) {
			endImmediately();
			return;
		}
		if (!SAWInvasionMission.isTargetActive(targetId) && !isEnding() && !isEnded()) {
			endAfterDelay();
		}
	}

	@Override
	protected void notifyEnded() {
		super.notifyEnded();
		if (Global.getSector() == null) return;
		Object raw = Global.getSector().getMemoryWithoutUpdate().get(memoryKey());
		if (raw == this) Global.getSector().getMemoryWithoutUpdate().unset(memoryKey());
	}

	@Override
	protected void addBulletPoints(TooltipMakerAPI info, ListInfoMode mode) {
		float pad = 3f;
		float opad = 10f;
		float initPad = pad;
		if (mode == ListInfoMode.IN_DESC) initPad = opad;
		Color tc = getBulletColorForMode(mode);
		bullet(info);
		String targetName = targetName();
		info.addPara("Targeting " + targetName, initPad, tc, Misc.getHighlightColor(), targetName);
		unindent(info);
	}

	@Override
	public void createSmallDescription(TooltipMakerAPI info, float width, float height) {
		FactionAPI faction = attacker();
		Color factionColor = faction != null ? faction.getBaseUIColor() : Misc.getHighlightColor();
		Color factionDark = faction != null ? faction.getDarkUIColor() : Misc.getDarkHighlightColor();
		float opad = 10f;

		if (faction != null && faction.getLogo() != null) {
			info.addImage(faction.getLogo(), width, 128, opad);
		}

		String prefix = faction != null ? faction.getPersonNamePrefix() : attackerName();
		String aOrAn = faction != null ? faction.getPersonNamePrefixAOrAn() : "A";
		info.addPara(Misc.ucFirst(aOrAn) + " %s invasion against " + targetName() + ".", opad,
				factionColor, prefix);

		info.addSectionHeading("Assessment", factionColor, factionDark, Alignment.MID, opad);
		info.addPara("The invading forces are traveling from " + sourceName() + " to " + targetName()
				+ ". An uninterrupted invasion takes the planet.", opad);

		info.addSectionHeading("Status", factionColor, factionDark, Alignment.MID, opad);
		if (isEnding() || isEnded() || !SAWInvasionMission.isTargetActive(targetId)) {
			info.addPara("The invasion of " + targetName() + " is over. The Second AI War continues.", opad);
		} else {
			info.addPara("The invasion is under way. The Second AI War continues.", opad);
		}

		addBulletPoints(info, ListInfoMode.IN_DESC);
	}

	@Override
	public String getIcon() {
		FactionAPI faction = attacker();
		if (faction != null && faction.getCrest() != null) return faction.getCrest();
		return Global.getSettings().getSpriteName("events", "ante_saw_balance");
	}

	@Override
	protected String getName() {
		return attackerName() + " Invasion";
	}

	@Override
	public FactionAPI getFactionForUIColors() {
		FactionAPI faction = attacker();
		if (faction != null) return faction;
		return super.getFactionForUIColors();
	}

	@Override
	public String getCommMessageSound() {
		if (isSendingUpdate()) return getSoundStandardUpdate();
		return getSoundColonyThreat();
	}

	@Override
	public SectorEntityToken getMapLocation(SectorMapAPI map) {
		MarketAPI target = findMarket(targetId);
		if (target != null) return target.getPrimaryEntity();
		return null;
	}

	@Override
	public Set<String> getIntelTags(SectorMapAPI map) {
		Set<String> tags = super.getIntelTags(map);
		tags.add(Tags.INTEL_MILITARY);
		tags.add(Tags.INTEL_STORY);
		if (attackerFactionId != null) tags.add(attackerFactionId);
		if (defenderFactionId != null) tags.add(defenderFactionId);
		return tags;
	}

	@Override
	public String getSortString() {
		return "Second AI War";
	}

	protected FactionAPI attacker() {
		if (Global.getSector() == null || attackerFactionId == null) return null;
		return Global.getSector().getFaction(attackerFactionId);
	}

	protected String attackerName() {
		FactionAPI faction = attacker();
		if (faction != null && faction.getDisplayName() != null) return faction.getDisplayName();
		return attackerFactionId != null ? attackerFactionId : "Unknown";
	}

	protected String targetName() {
		MarketAPI target = findMarket(targetId);
		if (target != null && target.getName() != null) return target.getName();
		if (SAWInvasionMission.SKATHI_TARGET.equals(targetId)) return "Skathi";
		return "Raesvelg";
	}

	protected String sourceName() {
		MarketAPI source = findMarket(sourceId);
		if (source != null && source.getName() != null) return source.getName();
		if (SAWInvasionMission.SKATHI_SOURCE.equals(sourceId)) return "Chicomoztoc";
		return "Culann";
	}

	protected static MarketAPI findMarket(String key) {
		if (key == null || Global.getSector() == null || Global.getSector().getEconomy() == null) return null;
		return Global.getSector().getEconomy().getMarket(key);
	}
}
