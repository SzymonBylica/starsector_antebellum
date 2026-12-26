package antebellum.intel.saw;

import java.awt.Color;
import java.util.Set;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.FactionAPI;
import com.fs.starfarer.api.campaign.TextPanelAPI;
import com.fs.starfarer.api.impl.campaign.ids.Factions;
import com.fs.starfarer.api.impl.campaign.ids.Tags;
import com.fs.starfarer.api.impl.campaign.intel.events.BaseEventIntel;
import com.fs.starfarer.api.impl.campaign.intel.events.BaseFactorTooltip;
import com.fs.starfarer.api.impl.campaign.intel.events.EventFactor;
import com.fs.starfarer.api.ui.Alignment;
import com.fs.starfarer.api.ui.SectorMapAPI;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.ui.TooltipMakerAPI.TooltipCreator;
import com.fs.starfarer.api.util.Misc;

/**
 * "Who is winning" meter for the Second AI War, built like vanilla's SDResolution: a two-sided bar where 0 is a
 * Tri-Tachyon victory and 500 a Hegemony victory, starting at 250, the middle of the bar. Close-to-victory marks
 * sit near each end, and last-ditch thresholds sit further out. The last-ditch thresholds set global memory flags
 * and do not draw markers. Reaching either end finishes the war event.
 */
public class SAWBalanceIntel extends BaseEventIntel {

	public static final int TRITACHYON_VICTORY = 0;
	public static final int HEGEMONY_DESPERATE = 80;
	public static final int TRITACHYON_CLOSE = 100;
	public static final int TRITACHYON_ADVANTAGE = 200;
	public static final int HEGEMONY_ADVANTAGE = 300;
	public static final int TRITACHYON_DESPERATE = 320;
	public static final int HEGEMONY_CLOSE = 400;
	public static final int HEGEMONY_VICTORY = 500;
	public static final int START = 250;
	/** Previous bar, kept so a save from the 0-400 war can be stretched onto the new scale. */
	public static final int PREVIOUS_HEGEMONY_VICTORY = 400;
	/** Older bar, before victory conditions were doubled from 200 to 400. */
	public static final int ORIGINAL_HEGEMONY_VICTORY = 200;

	public static final String KEY = "$ante_sawBalance_ref";
	public static final String MEM_HEGEMONY_DESPERATE = "$ante_saw_hegemonyDesperate";
	public static final String MEM_TRITACHYON_DESPERATE = "$ante_saw_tritachyonDesperate";
	/** Placeholder daily war-resource income. Production, spending, and raid disruption come later. */
	public static final int WAR_RESOURCE_DAILY_INCOME = 20;

	/** Order must follow progress, since BaseEventIntel compares stage ordinals. */
	public static enum Stage {
		TRITACHYON_VICTORY,
		HEGEMONY_DESPERATE,
		TRITACHYON_CLOSE,
		TRITACHYON_ADVANTAGE,
		HEGEMONY_ADVANTAGE,
		TRITACHYON_DESPERATE,
		HEGEMONY_CLOSE,
		HEGEMONY_VICTORY,
	}

	public static SAWBalanceIntel get() {
		return (SAWBalanceIntel) Global.getSector().getMemoryWithoutUpdate().get(KEY);
	}

	protected boolean hegemonyDesperate = false;
	protected boolean tritachyonDesperate = false;
	protected boolean hegemonyWon = false;
	protected boolean tritachyonWon = false;
	/** Unspent war-resource counters. A new war starts both at 0. Saved with this intel. */
	protected int hegemonyWarResources = 0;
	protected int tritachyonWarResources = 0;
	/** Campaign days accumulated toward the next daily income tick. */
	protected float warResourceDayProgress = 0f;

	public SAWBalanceIntel(TextPanelAPI text, boolean withIntelNotification) {
		super();
		Global.getSector().getMemoryWithoutUpdate().set(KEY, this);
		setup();
		Global.getSector().getIntelManager().addIntel(this, !withIntelNotification, text);
	}

	protected void setup() {
		factors.clear();
		stages.clear();

		setMaxProgress(HEGEMONY_VICTORY);

		addStage(Stage.TRITACHYON_VICTORY, TRITACHYON_VICTORY, StageIconSize.LARGE);
		addStage(Stage.TRITACHYON_CLOSE, TRITACHYON_CLOSE, StageIconSize.LARGE);
		addStage(Stage.TRITACHYON_ADVANTAGE, TRITACHYON_ADVANTAGE, StageIconSize.SMALL);
		addStage(Stage.HEGEMONY_ADVANTAGE, HEGEMONY_ADVANTAGE, StageIconSize.SMALL);
		addStage(Stage.HEGEMONY_CLOSE, HEGEMONY_CLOSE, StageIconSize.LARGE);
		addStage(Stage.HEGEMONY_VICTORY, HEGEMONY_VICTORY, StageIconSize.LARGE);

		getDataFor(Stage.TRITACHYON_VICTORY).showIconIfFirstStage = true;
		for (EventStageData esd : stages) {
			esd.keepIconBrightWhenLaterStageReached = true;
			esd.alwaysShowIconAtFullBrightness = true;
			// updates are sent from checkThresholds() instead, since this bar moves in both directions
			esd.sendIntelUpdateOnReaching = false;
		}

		addFactor(new SAWMonthlyFactor("Hegemony mobilization",
				"Placeholder. The Hegemony's numbers and logistics slowly push the war in its favor.", 3));
		addFactor(new SAWMonthlyFactor("Tri-Tachyon technological edge",
				"Placeholder. Tri-Tachyon's superior ships and fleet doctrine slowly push the war in its favor.", -3));

		setProgress(START);

		hegemonyWon = false;
		tritachyonWon = false;
	}

	protected Object readResolve() {
		adoptCurrentScale();
		return this;
	}

	/**
	 * A war saved on an older bar keeps its current score. The 0-200 bar is doubled onto the
	 * later numbers first. The 0-400 bar keeps the same score and only the Hegemony end moves to 500.
	 */
	public void adoptCurrentScale() {
		if (getMaxProgress() == HEGEMONY_VICTORY && hasCurrentMarkers()) return;
		int saved = getProgress();
		boolean sameScale = getMaxProgress() == HEGEMONY_VICTORY;
		if (getMaxProgress() == ORIGINAL_HEGEMONY_VICTORY) {
			saved = saved * 2;
		} else if (!sameScale && getMaxProgress() != PREVIOUS_HEGEMONY_VICTORY) {
			return;
		}
		boolean wasHegemonyDesperate = hegemonyDesperate;
		boolean wasTritachyonDesperate = tritachyonDesperate;
		setup();
		if (sameScale) {
			hegemonyDesperate = wasHegemonyDesperate;
			tritachyonDesperate = wasTritachyonDesperate;
		} else {
			hegemonyDesperate = false;
			tritachyonDesperate = false;
		}
		setProgress(saved);
	}

	protected boolean hasCurrentMarkers() {
		EventStageData tritachyonClose = getDataFor(Stage.TRITACHYON_CLOSE);
		EventStageData hegemonyClose = getDataFor(Stage.HEGEMONY_CLOSE);
		return tritachyonClose != null
				&& tritachyonClose.iconSize == StageIconSize.LARGE
				&& getDataFor(Stage.TRITACHYON_ADVANTAGE) != null
				&& getDataFor(Stage.HEGEMONY_ADVANTAGE) != null
				&& hegemonyClose != null
				&& hegemonyClose.iconSize == StageIconSize.LARGE
				&& getDataFor(Stage.HEGEMONY_DESPERATE) == null
				&& getDataFor(Stage.TRITACHYON_DESPERATE) == null;
	}

	@Override
	protected void notifyEnded() {
		super.notifyEnded();
		Global.getSector().getMemoryWithoutUpdate().unset(KEY);
	}

	@Override
	public void setProgress(int progress) {
		if (progress <= TRITACHYON_VICTORY) tritachyonWon = true;
		if (progress >= HEGEMONY_VICTORY) hegemonyWon = true;
		super.setProgress(progress);
	}

	@Override
	protected void advanceImpl(float amount) {
		super.advanceImpl(amount);
		advanceWarResources(amount);
		checkThresholds(getTextPanelForStageChange());
	}

	/**
	 * While the war intel is running, each side gains the hardcoded daily income once per campaign day.
	 * Points are not spent yet, so fleet missions keep spawning as they do now.
	 */
	protected void advanceWarResources(float amount) {
		if (isEnding() || isEnded() || !SecondAIWar.isActive()) return;
		if (Global.getSector() == null || Global.getSector().getClock() == null) return;
		float days = Global.getSector().getClock().convertToDays(amount);
		if (days <= 0f) return;
		warResourceDayProgress += days;
		int completed = (int) warResourceDayProgress;
		if (completed <= 0) return;
		warResourceDayProgress -= completed;
		int gain = completed * WAR_RESOURCE_DAILY_INCOME;
		hegemonyWarResources += gain;
		tritachyonWarResources += gain;
	}

	/** Called every frame and right after debug adjustments, so changes made in a paused dialog apply at once. */
	public void checkThresholds(TextPanelAPI text) {
		if (isEnding() || isEnded()) return;

		if (hegemonyWon || tritachyonWon) {
			Stage stage = hegemonyWon ? Stage.HEGEMONY_VICTORY : Stage.TRITACHYON_VICTORY;
			String winner = hegemonyWon ? Factions.HEGEMONY : Factions.TRITACHYON;
			sendUpdateIfPlayerHasIntel(getDataFor(stage), text);
			SecondAIWar.finish(winner);
			return;
		}

		if (!hegemonyDesperate && progress <= HEGEMONY_DESPERATE) {
			hegemonyDesperate = true;
			Global.getSector().getMemoryWithoutUpdate().set(MEM_HEGEMONY_DESPERATE, true);
		}
		if (!tritachyonDesperate && progress >= TRITACHYON_DESPERATE) {
			tritachyonDesperate = true;
			Global.getSector().getMemoryWithoutUpdate().set(MEM_TRITACHYON_DESPERATE, true);
		}
	}

	@Override
	protected void addBulletPoints(TooltipMakerAPI info, ListInfoMode mode, boolean isUpdate, Color tc, float initPad) {
		if (addEventFactorBulletPoints(info, mode, isUpdate, tc, initPad)) {
			return;
		}
		if (isUpdate && getListInfoParam() instanceof EventStageData) {
			EventStageData esd = (EventStageData) getListInfoParam();
			if (esd.id == Stage.HEGEMONY_VICTORY) {
				info.addPara("The Hegemony declares victory", tc, initPad);
			} else if (esd.id == Stage.TRITACHYON_VICTORY) {
				info.addPara("Tri-Tachyon declares victory", tc, initPad);
			}
		}
	}

	@Override
	public void addStageDescriptionText(TooltipMakerAPI info, float width, Object stageId) {
		EventStageData stage = getDataFor(stageId);
		if (stage == null) return;
		if (isStageActiveAndLast(stageId)) {
			info.addPara("Determines whether the Hegemony or Tri-Tachyon prevails in the war over the right to "
					+ "inspect for illegal AI development. Neither side can afford to lose, and neither can quite afford "
					+ "to win.", 0f);
		}
	}

	/**
	 * Sits under the victory-points bar and stage text, above the monthly and one-time factor tables.
	 * Uses the same two-column table style as those factor panels.
	 */
	@Override
	public void afterStageDescriptions(TooltipMakerAPI main) {
		float opad = 10f;
		float barW = getBarWidth();
		Color heading = getFactionForUIColors().getBaseUIColor();
		Color headingBg = getFactionForUIColors().getDarkUIColor();
		main.addSectionHeading("War resources", heading, headingBg, Alignment.MID, opad);

		float colW = (barW - opad) / 2f;
		TooltipMakerAPI heg = main.beginSubTooltip(colW);
		addWarResourceColumn(heg, Factions.HEGEMONY, hegemonyWarResources, colW);
		main.endSubTooltip();

		TooltipMakerAPI tt = main.beginSubTooltip(colW);
		addWarResourceColumn(tt, Factions.TRITACHYON, tritachyonWarResources, colW);
		main.endSubTooltip();

		float colH = Math.max(heg.getHeightSoFar(), tt.getHeightSoFar());
		heg.getPosition().setHeight(colH);
		tt.getPosition().setHeight(colH);
		heg.setHeightSoFar(colH);
		tt.setHeightSoFar(colH);

		main.addCustom(heg, opad);
		main.addCustomDoNotSetPosition(tt).getPosition().rightOfTop(heg, opad);
	}

	protected void addWarResourceColumn(TooltipMakerAPI info, String factionId, int points, float width) {
		FactionAPI faction = Global.getSector().getFaction(factionId);
		if (faction == null) return;
		Color c = faction.getBaseUIColor();
		Color bg = faction.getDarkUIColor();
		info.addSectionHeading(faction.getDisplayName(), c, bg, Alignment.MID, 0f);

		float valueW = 48f;
		info.beginTable2(faction, 20f, false, false,
				"War resources", width - valueW - 3f,
				"Points", valueW);
		info.addRowWithGlow(Alignment.LMID, Misc.getTextColor(), "Daily income",
				Alignment.RMID, Misc.getPositiveHighlightColor(), "+" + WAR_RESOURCE_DAILY_INCOME);
		info.addRowWithGlow(Alignment.LMID, Misc.getTextColor(), "Points",
				Alignment.RMID, Misc.getHighlightColor(), "" + points);
		info.addTable("", -1, 3f);
		info.getPrev().getPosition().setXAlignOffset(-5f);
	}

	@Override
	public TooltipCreator getStageTooltipImpl(Object stageId) {
		final EventStageData esd = getDataFor(stageId);
		if (esd == null) return null;
		return new BaseFactorTooltip() {
			@Override
			public void createTooltip(TooltipMakerAPI tooltip, boolean expanded, Object tooltipParam) {
				float opad = 10f;
				if (esd.id == Stage.HEGEMONY_VICTORY) {
					tooltip.addTitle("Hegemony Victory");
					tooltip.addPara("Tri-Tachyon submits to Hegemony inspections, and the Hegemony's claim to police "
							+ "the Sector goes unchallenged for a generation.", opad);
				} else if (esd.id == Stage.TRITACHYON_VICTORY) {
					tooltip.addTitle("Tri-Tachyon Victory");
					tooltip.addPara("The Hegemony abandons its demand for inspections, and the megacorporations learn "
							+ "that the Hegemony can be defied.", opad);
				} else if (esd.id == Stage.TRITACHYON_CLOSE) {
					tooltip.addTitle("Tri-Tachyon is close to victory");
				} else if (esd.id == Stage.TRITACHYON_ADVANTAGE) {
					tooltip.addTitle("Tri-Tachyon gains an advantage");
				} else if (esd.id == Stage.HEGEMONY_ADVANTAGE) {
					tooltip.addTitle("Hegemony gains an advantage");
				} else if (esd.id == Stage.HEGEMONY_CLOSE) {
					tooltip.addTitle("Hegemony is close to victory");
				}
				esd.addProgressReq(tooltip, opad);
			}
		};
	}

	@Override
	public String getIcon() {
		return Global.getSettings().getSpriteName("events", "ante_saw_balance");
	}

	@Override
	protected String getStageIconImpl(Object stageId) {
		EventStageData esd = getDataFor(stageId);
		if (esd == null) return null;
		if (esd.id == Stage.HEGEMONY_VICTORY) return Global.getSettings().getSpriteName("events", "ante_saw_hegemony");
		if (esd.id == Stage.TRITACHYON_VICTORY) return Global.getSettings().getSpriteName("events", "ante_saw_tritachyon");
		return Global.getSettings().getSpriteName("events", "ante_saw_desperate");
	}

	@Override
	public Color getBarColor() {
		Color color = Global.getSector().getFaction(Factions.HEGEMONY).getBaseUIColor();
		return Misc.interpolateColor(color, Color.black, 0.25f);
	}

	@Override
	protected String getName() {
		return "Second AI War";
	}

	@Override
	public Set<String> getIntelTags(SectorMapAPI map) {
		Set<String> tags = super.getIntelTags(map);
		tags.add(Tags.INTEL_STORY);
		tags.add(Factions.HEGEMONY);
		tags.add(Factions.TRITACHYON);
		return tags;
	}

	@Override
	protected void notifyStageReached(EventStageData stage) {
	}

	@Override
	public boolean withMonthlyFactors() {
		return true;
	}

	@Override
	protected String getSoundForOneTimeFactorUpdate(EventFactor factor) {
		return null;
	}
}
