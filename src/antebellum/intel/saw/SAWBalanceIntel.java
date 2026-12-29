package antebellum.intel.saw;

import java.awt.Color;
import java.util.List;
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
import com.fs.starfarer.api.ui.CustomPanelAPI;
import com.fs.starfarer.api.ui.EventProgressBarAPI;
import com.fs.starfarer.api.ui.SectorMapAPI;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.ui.TooltipMakerAPI.TooltipCreator;
import com.fs.starfarer.api.ui.TooltipMakerAPI.TooltipLocation;
import com.fs.starfarer.api.ui.UIComponentAPI;
import com.fs.starfarer.api.util.Misc;

/**
 * "Who is winning" meter for the Second AI War, built like vanilla's SDResolution: a two-sided bar where 0 is a
 * Tri-Tachyon victory and 700 a Hegemony victory, starting at 350, the middle of the bar. Close-to-victory marks
 * sit near each end, and last-ditch thresholds sit further out. The last-ditch thresholds set global memory flags
 * and do not draw markers. Strategic bombing markers sit at 150 and 550. Slight-win invasion markers sit at 250 and 450.
 * Reaching either end finishes the war event.
 */
public class SAWBalanceIntel extends BaseEventIntel {

	public static final int TRITACHYON_VICTORY = 0;
	public static final int TRITACHYON_CLOSE = 100;
	/** Tri-Tachyon is ahead. The Hegemony launches strategic bombing of Eochu Bres. */
	public static final int EOCHU_STRATEGIC_BOMBING = 150;
	/** Shifted by +100 from the previous 80 mark so a migrated save keeps the same desperation. */
	public static final int HEGEMONY_DESPERATE = 180;
	/** Tri-Tachyon has a slight advantage. Tri-Tachyon invades Raesvelg. */
	public static final int TRITACHYON_ADVANTAGE = 250;
	/** Shifted by +100 from the previous 320 mark so a migrated save keeps the same desperation. */
	public static final int TRITACHYON_DESPERATE = 420;
	/** The Hegemony has a slight advantage. The Hegemony invades Skathi. */
	public static final int HEGEMONY_ADVANTAGE = 450;
	/** The Hegemony is ahead. Tri-Tachyon launches strategic bombing of Nachiketa. */
	public static final int NACHIKETA_STRATEGIC_BOMBING = 550;
	public static final int HEGEMONY_CLOSE = 600;
	public static final int HEGEMONY_VICTORY = 700;
	public static final int START = 350;
	/** Added to a save from the previous 0-500 bar. Old start 250 becomes 350. */
	public static final int SCALE_SHIFT = 100;
	/** Previous bar, 0-500 starting at 250. */
	public static final int PRIOR_HEGEMONY_VICTORY = 500;
	/** Older bar, kept so a save from the 0-400 war can be stretched onto the new scale. */
	public static final int PREVIOUS_HEGEMONY_VICTORY = 400;
	/** Older bar, before victory conditions were doubled from 200 to 400. */
	public static final int ORIGINAL_HEGEMONY_VICTORY = 200;
	/** Vanilla BaseEventIntel width. Independent of the 0-700 event numbers. */
	public static final float BAR_WIDTH = 750f;
	/** Large stage icons are 48 wide. This inset keeps the 0 and 700 markers inside the panel. */
	public static final float BAR_SIDE_INSET = 28f;

	public static final String KEY = "$ante_sawBalance_ref";
	public static final String MEM_HEGEMONY_DESPERATE = "$ante_saw_hegemonyDesperate";
	public static final String MEM_TRITACHYON_DESPERATE = "$ante_saw_tritachyonDesperate";

	/** Order must follow progress, since BaseEventIntel compares stage ordinals. */
	public static enum Stage {
		TRITACHYON_VICTORY,
		TRITACHYON_CLOSE,
		EOCHU_STRATEGIC_BOMBING,
		HEGEMONY_DESPERATE,
		TRITACHYON_ADVANTAGE,
		TRITACHYON_DESPERATE,
		HEGEMONY_ADVANTAGE,
		NACHIKETA_STRATEGIC_BOMBING,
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
		addStage(Stage.EOCHU_STRATEGIC_BOMBING, EOCHU_STRATEGIC_BOMBING, StageIconSize.SMALL);
		addStage(Stage.TRITACHYON_ADVANTAGE, TRITACHYON_ADVANTAGE, StageIconSize.SMALL);
		addStage(Stage.HEGEMONY_ADVANTAGE, HEGEMONY_ADVANTAGE, StageIconSize.SMALL);
		addStage(Stage.NACHIKETA_STRATEGIC_BOMBING, NACHIKETA_STRATEGIC_BOMBING, StageIconSize.SMALL);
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
				"Partly implemented. The Hegemony's numbers and logistics slowly push the war in its favor.", 3));
		addFactor(new SAWMonthlyFactor("Tri-Tachyon technological edge",
				"Partly implemented. Tri-Tachyon's superior ships and fleet doctrine slowly push the war in its favor.", -3));

		setProgress(START);

		hegemonyWon = false;
		tritachyonWon = false;
	}

	protected Object readResolve() {
		adoptCurrentScale();
		return this;
	}

	/**
	 * A war saved on an older bar keeps the same side of the new center.
	 * The 0-200 bar is doubled first. Every older score is then shifted by +100,
	 * so a save at the previous start of 250 becomes 350.
	 */
	public void adoptCurrentScale() {
		if (getMaxProgress() == HEGEMONY_VICTORY && hasCurrentMarkers()) return;
		int saved = getProgress();
		int oldMax = getMaxProgress();
		if (oldMax == ORIGINAL_HEGEMONY_VICTORY) {
			saved = saved * 2 + SCALE_SHIFT;
		} else if (oldMax == PREVIOUS_HEGEMONY_VICTORY || oldMax == PRIOR_HEGEMONY_VICTORY) {
			saved = saved + SCALE_SHIFT;
		} else if (oldMax != HEGEMONY_VICTORY) {
			return;
		}
		if (saved < TRITACHYON_VICTORY) saved = TRITACHYON_VICTORY;
		if (saved > HEGEMONY_VICTORY) saved = HEGEMONY_VICTORY;
		setup();
		hegemonyDesperate = saved <= HEGEMONY_DESPERATE;
		tritachyonDesperate = saved >= TRITACHYON_DESPERATE;
		if (hegemonyDesperate) {
			Global.getSector().getMemoryWithoutUpdate().set(MEM_HEGEMONY_DESPERATE, true);
		}
		if (tritachyonDesperate) {
			Global.getSector().getMemoryWithoutUpdate().set(MEM_TRITACHYON_DESPERATE, true);
		}
		setProgress(saved);
	}

	protected boolean hasCurrentMarkers() {
		EventStageData tritachyonClose = getDataFor(Stage.TRITACHYON_CLOSE);
		EventStageData hegemonyClose = getDataFor(Stage.HEGEMONY_CLOSE);
		EventStageData eochu = getDataFor(Stage.EOCHU_STRATEGIC_BOMBING);
		EventStageData raesvelg = getDataFor(Stage.TRITACHYON_ADVANTAGE);
		EventStageData skathi = getDataFor(Stage.HEGEMONY_ADVANTAGE);
		EventStageData nachiketa = getDataFor(Stage.NACHIKETA_STRATEGIC_BOMBING);
		EventStageData victory = getDataFor(Stage.HEGEMONY_VICTORY);
		return tritachyonClose != null
				&& tritachyonClose.iconSize == StageIconSize.LARGE
				&& tritachyonClose.progress == TRITACHYON_CLOSE
				&& eochu != null && eochu.progress == EOCHU_STRATEGIC_BOMBING
				&& raesvelg != null && raesvelg.progress == TRITACHYON_ADVANTAGE
				&& skathi != null && skathi.progress == HEGEMONY_ADVANTAGE
				&& nachiketa != null && nachiketa.progress == NACHIKETA_STRATEGIC_BOMBING
				&& hegemonyClose != null
				&& hegemonyClose.iconSize == StageIconSize.LARGE
				&& hegemonyClose.progress == HEGEMONY_CLOSE
				&& victory != null && victory.progress == HEGEMONY_VICTORY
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
		SAWWarResources.noteIncomeChanges();
		advanceWarResources(amount);
		checkThresholds(getTextPanelForStageChange());
	}

	/**
	 * While the war intel is running, each side gains its current daily income once per campaign day.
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
		hegemonyWarResources += completed * SAWWarResources.dailyIncome(Factions.HEGEMONY);
		tritachyonWarResources += completed * SAWWarResources.dailyIncome(Factions.TRITACHYON);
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

		SAWWarBarEvents.noteBalance(progress);
		SAWStrategicBombing.ensureFromBalance(progress);
		SAWSlightWinInvasion.ensureFromBalance(progress);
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
			} else if (esd.id == Stage.EOCHU_STRATEGIC_BOMBING) {
				info.addPara("The Hegemony launches strategic bombing of Eochu Bres", tc, initPad);
			} else if (esd.id == Stage.NACHIKETA_STRATEGIC_BOMBING) {
				info.addPara("Tri-Tachyon launches strategic bombing of Nachiketa", tc, initPad);
			} else if (esd.id == Stage.TRITACHYON_ADVANTAGE) {
				info.addPara("Tri-Tachyon invades Raesvelg", tc, initPad);
			} else if (esd.id == Stage.HEGEMONY_ADVANTAGE) {
				info.addPara("The Hegemony invades Skathi", tc, initPad);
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
			info.addPara(SAWCeasefire.warScreenStatus(), 10f);
		}
	}

	/**
	 * Same layout as BaseEventIntel, except the war-resource panel sits under the monthly and
	 * one-time factor tables instead of between the stage text and those tables.
	 */
	@Override
	public void createLargeDescription(CustomPanelAPI panel, float width, float height) {
		float opad = 10f;
		uiWidth = visiblePanelWidth(panel, width);

		TooltipMakerAPI main = panel.createUIElement(uiWidth, height, true);

		main.setTitleOrbitronVeryLarge();
		main.addTitle(getName(), Misc.getBasePlayerColor());

		float extraXOff = getBarXOffset();
		EventProgressBarAPI bar = main.addEventProgressBar(this, 100f);
		if (extraXOff != 0) {
			bar.getPosition().setXAlignOffset(extraXOff);
			main.addSpacer(0f).getPosition().setXAlignOffset(-extraXOff);
		}
		TooltipCreator barTC = getBarTooltip();
		if (barTC != null) {
			main.addTooltipToPrevious(barTC, TooltipLocation.BELOW, false);
		}

		for (EventStageData curr : stages) {
			if (curr.progress <= 0 && !curr.showIconIfFirstStage) continue;
			if (RANDOM_EVENT_NONE.equals(curr.rollData)) continue;
			if (curr.wasEverReached && curr.isOneOffEvent && !curr.isRepeatable) continue;

			if (curr.hideIconWhenPastStageUnlessLastActive
					&& curr.progress <= progress
					&& getLastActiveStage(true) != curr) {
				continue;
			}

			EventStageDisplayData data = createDisplayData(curr.id);
			UIComponentAPI marker = main.addEventStageMarker(data);
			float xOff = bar.getXCoordinateForProgress(curr.progress) - bar.getPosition().getX();
			xOff += extraXOff;
			marker.getPosition().aboveLeft(bar, data.downLineLength).setXAlignOffset(xOff - data.size / 2f - 1);

			TooltipCreator tc = getStageTooltip(curr.id);
			if (tc != null) {
				main.addTooltipTo(tc, marker, TooltipLocation.LEFT, false);
			}
		}

		{
			UIComponentAPI marker = main.addEventProgressMarker(this);
			float xOff = bar.getXCoordinateForProgress(progress) - bar.getPosition().getX();
			marker.getPosition().belowLeft(bar, -getBarProgressIndicatorHeight() * 0.5f - 2)
					.setXAlignOffset(xOff - getBarProgressIndicatorWidth() / 2 - 1);
		}

		main.addSpacer(opad);
		main.addSpacer(opad);
		for (EventStageData curr : stages) {
			if (curr.wasEverReached && curr.isOneOffEvent && !curr.isRepeatable) continue;
			addStageDescriptionWithImage(main, curr.id);
		}

		afterStageDescriptions(main);

		float barW = getBarWidth();
		float factorWidth = (barW - opad) / 2f;

		if (withMonthlyFactors() != withOneTimeFactors()) {
			factorWidth = (int) (barW * 0.6f);
		}

		TooltipMakerAPI mFac = main.beginSubTooltip(factorWidth);

		Color c = getFactionForUIColors().getBaseUIColor();
		Color bg = getFactionForUIColors().getDarkUIColor();
		mFac.addSectionHeading("Monthly factors", c, bg, Alignment.MID, opad).getPosition().setXAlignOffset(-5f);

		float strW = 40f;
		float rh = 20f;
		mFac.beginTable2(getFactionForUIColors(), rh, false, false,
				"Monthly factors", factorWidth - strW - 3,
				"Progress", strW);

		for (EventFactor factor : factors) {
			if (factor.isOneTime()) continue;
			if (!factor.shouldShow(this)) continue;

			String desc = factor.getDesc(this);
			if (desc != null) {
				mFac.addRowWithGlow(Alignment.LMID, factor.getDescColor(this), desc,
						Alignment.RMID, factor.getProgressColor(this), factor.getProgressStr(this));
				TooltipCreator t = factor.getMainRowTooltip(this);
				if (t != null) {
					mFac.addTooltipToAddedRow(t, TooltipLocation.RIGHT, false);
				}
			}
			factor.addExtraRows(mFac, this);
		}

		mFac.addTable("None", -1, opad);
		mFac.getPrev().getPosition().setXAlignOffset(-5);

		main.endSubTooltip();

		CustomPanelAPI oFac = SAWOneTimeFactorList.build(panel, this, factorWidth, c, bg, opad);

		if (withMonthlyFactors() && withOneTimeFactors()) {
			UIComponentAPI monthly = main.addCustom(mFac, opad * 2f);
			main.addCustomDoNotSetPosition(oFac).getPosition().rightOfTop(mFac, opad);
			shiftWithBar(monthly, extraXOff);
		} else if (withMonthlyFactors()) {
			shiftWithBar(main.addCustom(mFac, opad * 2f), extraXOff);
		} else if (withOneTimeFactors()) {
			shiftWithBar(main.addCustom(oFac, opad * 2f), extraXOff);
		}

		addWarResourcesPanel(main);

		panel.addUIElement(main).inTL(0, 0);
	}

	/**
	 * Sits under the monthly and one-time factor tables.
	 * Uses the same two-column table style as those factor panels.
	 */
	protected void addWarResourcesPanel(TooltipMakerAPI main) {
		float opad = 10f;
		float barW = getBarWidth();
		float colW = (barW - opad) / 2f;
		Color heading = getFactionForUIColors().getBaseUIColor();
		Color headingBg = getFactionForUIColors().getDarkUIColor();
		// Same span as the monthly and one-time factor columns above.
		main.addSectionHeading("War resources", heading, headingBg, Alignment.MID, barW, opad)
				.getPosition().setXAlignOffset(-5f + getBarXOffset());
		int sourceRows = Math.max(
				SAWWarResources.sourcesFor(Factions.HEGEMONY).size(),
				SAWWarResources.sourcesFor(Factions.TRITACHYON).size());
		if (sourceRows < 1) sourceRows = 1;

		TooltipMakerAPI heg = main.beginSubTooltip(colW);
		addWarResourceColumn(heg, Factions.HEGEMONY, hegemonyWarResources, colW, sourceRows);
		main.endSubTooltip();

		TooltipMakerAPI tt = main.beginSubTooltip(colW);
		addWarResourceColumn(tt, Factions.TRITACHYON, tritachyonWarResources, colW, sourceRows);
		main.endSubTooltip();

		float colH = Math.max(heg.getHeightSoFar(), tt.getHeightSoFar());
		heg.getPosition().setHeight(colH);
		tt.getPosition().setHeight(colH);
		heg.setHeightSoFar(colH);
		tt.setHeightSoFar(colH);

		UIComponentAPI hegComp = main.addCustom(heg, opad);
		main.addCustomDoNotSetPosition(tt).getPosition().rightOfTop(heg, opad);
		shiftWithBar(hegComp, getBarXOffset());
	}

	/** Keep the factor tables and war-resource columns under the centered bar. */
	protected void shiftWithBar(UIComponentAPI comp, float extraXOff) {
		if (comp == null || extraXOff == 0f) return;
		comp.getPosition().setXAlignOffset(extraXOff);
	}

	/**
	 * The large intel panel is the visible width. Prefer that over a wider layout value,
	 * so the 750 bar is centered in the panel the player sees.
	 */
	protected float visiblePanelWidth(CustomPanelAPI panel, float width) {
		if (panel != null && panel.getPosition() != null) {
			float panelW = panel.getPosition().getWidth();
			if (panelW > 0f && (width <= 0f || panelW < width)) return panelW;
		}
		return width;
	}

	protected void addWarResourceColumn(TooltipMakerAPI info, String factionId, int points, float width,
			int sourceRows) {
		FactionAPI faction = Global.getSector().getFaction(factionId);
		if (faction == null) return;
		Color c = faction.getBaseUIColor();
		Color bg = faction.getDarkUIColor();
		// Same heading offset as the factor tables, so the title sits on the column.
		info.addSectionHeading(faction.getDisplayName(), c, bg, Alignment.MID, 0f)
				.getPosition().setXAlignOffset(-5f);

		int income = SAWWarResources.dailyIncome(factionId);
		int incomeMax = SAWWarResources.dailyMax(factionId);
		float valueW = 56f;
		float labelW = width - valueW - 3f;

		info.beginTable2(faction, 20f, false, false,
				"War resources", labelW,
				"Points", valueW);
		info.addRowWithGlow(Alignment.LMID, Misc.getTextColor(), "Points",
				Alignment.RMID, Misc.getHighlightColor(), "" + points);
		info.addTable("", -1, 3f);
		info.getPrev().getPosition().setXAlignOffset(-5f);

		info.beginTable2(faction, 20f, false, false,
				"Income", labelW,
				"Per day", valueW);
		info.addRowWithGlow(Alignment.LMID, Misc.getTextColor(), "Daily income",
				Alignment.RMID, SAWWarResources.colorFor(income, incomeMax),
				income + "/" + incomeMax);
		info.addTable("", -1, 3f);
		info.getPrev().getPosition().setXAlignOffset(-5f);

		info.addSpacer(10f);
		info.beginTable2(faction, 20f, false, false,
				"Source", labelW,
				"Current", valueW);
		List<SAWWarResources.Source> sources = SAWWarResources.sourcesFor(factionId);
		if (sources.isEmpty()) {
			info.addRowWithGlow(Alignment.LMID, Misc.getGrayColor(), "None",
					Alignment.RMID, Misc.getGrayColor(), "0/0");
		} else {
			for (SAWWarResources.Source source : sources) {
				info.addRowWithGlow(Alignment.LMID, Misc.getTextColor(), source.label,
						Alignment.RMID, source.valueColor(), source.currentMaxText());
			}
		}
		int shown = sources.isEmpty() ? 1 : sources.size();
		for (int i = shown; i < sourceRows; i++) {
			info.addRowWithGlow(Alignment.LMID, Misc.getGrayColor(), "",
					Alignment.RMID, Misc.getGrayColor(), "");
		}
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
				} else if (esd.id == Stage.EOCHU_STRATEGIC_BOMBING) {
					tooltip.addTitle("Hegemony strategic bombing of Eochu Bres");
					tooltip.addPara("Tri-Tachyon is ahead. The Hegemony launches a desperate strategic bombing of Eochu Bres.", opad);
				} else if (esd.id == Stage.TRITACHYON_ADVANTAGE) {
					tooltip.addTitle("Tri-Tachyon gains an advantage");
					tooltip.addPara("Tri-Tachyon has a slight advantage. Tri-Tachyon launches an invasion of Raesvelg.", opad);
				} else if (esd.id == Stage.HEGEMONY_ADVANTAGE) {
					tooltip.addTitle("Hegemony gains an advantage");
					tooltip.addPara("The Hegemony has a slight advantage. The Hegemony launches an invasion of Skathi.", opad);
				} else if (esd.id == Stage.NACHIKETA_STRATEGIC_BOMBING) {
					tooltip.addTitle("Tri-Tachyon strategic bombing of Nachiketa");
					tooltip.addPara("The Hegemony is ahead. Tri-Tachyon launches a desperate strategic bombing of Nachiketa.", opad);
				} else if (esd.id == Stage.HEGEMONY_CLOSE) {
					tooltip.addTitle("Hegemony is close to victory");
				}
				String status = SAWWarBarEvents.tooltipStatus(esd.id);
				if (status != null) {
					tooltip.addPara(status, opad);
				}
				esd.addProgressReq(tooltip, opad);
			}
		};
	}

	@Override
	public float getBarWidth() {
		return BAR_WIDTH;
	}

	@Override
	public float getBarXOffset() {
		if (uiWidth <= 0f) return BAR_SIDE_INSET;
		float centered = (uiWidth - BAR_WIDTH) / 2f;
		float maxOffset = uiWidth - BAR_WIDTH - BAR_SIDE_INSET;
		if (maxOffset < BAR_SIDE_INSET) return BAR_SIDE_INSET;
		if (centered < BAR_SIDE_INSET) return BAR_SIDE_INSET;
		if (centered > maxOffset) return maxOffset;
		return centered;
	}

	/**
	 * Vanilla labels only the next unreached stage. Every marker prints its required points.
	 */
	@Override
	protected String getStageLabel(Object stageId) {
		EventStageData stage = getDataFor(stageId);
		if (stage == null) return null;
		return "" + stage.progress;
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
		if (esd.id == Stage.TRITACHYON_VICTORY
				|| esd.id == Stage.TRITACHYON_CLOSE
				|| esd.id == Stage.TRITACHYON_ADVANTAGE
				|| esd.id == Stage.NACHIKETA_STRATEGIC_BOMBING) {
			return Global.getSettings().getSpriteName("events", "ante_saw_tritachyon");
		}
		if (esd.id == Stage.EOCHU_STRATEGIC_BOMBING) {
			return Global.getSettings().getSpriteName("events", "ante_saw_hegemony");
		}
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
