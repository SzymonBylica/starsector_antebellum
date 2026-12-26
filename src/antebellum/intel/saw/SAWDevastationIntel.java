package antebellum.intel.saw;

import java.awt.Color;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

import com.fs.starfarer.api.Global;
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

import antebellum.AntebellumModPlugin;

/**
 * Sector-wide devastation caused by the Second AI War, built like vanilla's SDDevastation,
 * with Askonia-style stage icons and descriptions. The bar now runs from 0 to 600.
 * Interest points sit on the same bar.
 * Map effects at configured devastation thresholds run from {@link #setProgress(int)} via {@link SAWMapEffects}.
 */
public class SAWDevastationIntel extends BaseEventIntel {

	public static final int PROGRESS_MAX = 600;
	public static final int PROGRESS_1 = 100;
	public static final int PROGRESS_2 = 200;
	public static final int PROGRESS_3 = 300;
	public static final int PROGRESS_4 = 400;
	public static final int PROGRESS_5 = 500;
	/** Previous bar end, kept so a save from the 500-point war can be stretched onto the new scale. */
	public static final int PREVIOUS_PROGRESS_MAX = 500;

	public static final String KEY = "$ante_sawDevastation_ref";
	/** Highest devastation level reached so far, kept after the war ends for endings and later content. */
	public static final String MEM_LEVEL = "$ante_saw_devastationLevel";

	/** Cycle * 12 + month of the last monthly devastation log. 0 means no month has been logged yet. */
	protected int lastMonthlyLogKey;

	/** Order must follow progress, since BaseEventIntel compares stage ordinals. */
	public static enum Stage {
		START,
		EPIPHANY,
		LEVEL_1,
		DONN,
		LEVEL_2,
		QARAS,
		LEVEL_3,
		KANNI,
		LEVEL_4,
		PORT_TSE,
		KANTA,
		NACHIKETA,
		FINAL,
	}

	public static SAWDevastationIntel get() {
		return (SAWDevastationIntel) Global.getSector().getMemoryWithoutUpdate().get(KEY);
	}

	public SAWDevastationIntel(TextPanelAPI text, boolean withIntelNotification) {
		super();
		Global.getSector().getMemoryWithoutUpdate().set(KEY, this);
		setup();
		Global.getSector().getIntelManager().addIntel(this, !withIntelNotification, text);
	}

	protected void setup() {
		factors.clear();
		stages.clear();

		setMaxProgress(PROGRESS_MAX);
		setupStages();

		addFactor(new SAWDevastationMonthlyFactor());
	}

	protected void setupStages() {
		stages.clear();
		addStage(Stage.START, 0);
		addStage(Stage.EPIPHANY, SAWDevastationThresholds.EPIPHANY_PATHERS, StageIconSize.SMALL);
		addStage(Stage.LEVEL_1, SAWDevastationThresholds.GARNIR_PIRATES, StageIconSize.SMALL);
		addStage(Stage.DONN, SAWDevastationThresholds.DONN_PIRATES, StageIconSize.SMALL);
		addStage(Stage.LEVEL_2, SAWDevastationThresholds.HANAN_PACHA_AND_KILLA, StageIconSize.LARGE);
		addStage(Stage.QARAS, SAWDevastationThresholds.QARAS_UNREST, StageIconSize.SMALL);
		addStage(Stage.LEVEL_3, SAWDevastationThresholds.SUN_STEPS_DOWN, StageIconSize.LARGE);
		addStage(Stage.KANNI, SAWDevastationThresholds.KANNI_MERCENARIES, StageIconSize.SMALL);
		addStage(Stage.LEVEL_4, SAWDevastationThresholds.DERINKUYU_REBELLION, StageIconSize.SMALL);
		addStage(Stage.PORT_TSE, SAWDevastationThresholds.PORT_TSE_MERCENARIES, StageIconSize.SMALL);
		addStage(Stage.KANTA, SAWDevastationThresholds.KANTA_TIBICENA, StageIconSize.SMALL);
		addStage(Stage.NACHIKETA, SAWDevastationThresholds.NACHIKETA_BOMBING, StageIconSize.SMALL);
		addStage(Stage.FINAL, SAWDevastationThresholds.EOCHU_BRES_ATTACKED, StageIconSize.LARGE);
	}

	protected Object readResolve() {
		adoptInterestStages();
		adoptMonthlyFactor();
		return this;
	}

	/**
	 * A save from the placeholder +10 attrition keeps that monthly factor.
	 * Replace it with the unrestricted-warfare tick.
	 */
	public void adoptMonthlyFactor() {
		boolean found = false;
		List<EventFactor> copy = new ArrayList<EventFactor>(getFactors());
		for (int i = 0; i < copy.size(); i++) {
			EventFactor factor = copy.get(i);
			if (factor instanceof SAWDevastationMonthlyFactor) {
				found = true;
			} else if (factor instanceof SAWMonthlyFactor) {
				removeFactor(factor);
			}
		}
		if (!found) addFactor(new SAWDevastationMonthlyFactor());
	}

	/**
	 * Monthly progress is applied on each economy tick. Skip those ticks during the
	 * temporary ceasefire so a leftover fraction cannot still raise devastation.
	 */
	@Override
	public void reportEconomyTick(int iterIndex) {
		if (SAWCeasefire.isActive()) return;
		super.reportEconomyTick(iterIndex);
		logMonthlyTick();
	}

	/**
	 * One line when the campaign month changes. Economy ticks apply the monthly
	 * amount in slices, so this does not log every tick.
	 */
	protected void logMonthlyTick() {
		if (Global.getSector() == null || Global.getSector().getClock() == null) return;
		int key = Global.getSector().getClock().getCycle() * 12 + Global.getSector().getClock().getMonth();
		if (lastMonthlyLogKey <= 0) {
			lastMonthlyLogKey = key;
			return;
		}
		if (key == lastMonthlyLogKey) return;
		lastMonthlyLogKey = key;
		int monthly = SAWDevastationScore.monthlyPoints();
		if (monthly == 0) return;
		AntebellumModPlugin.log.info("Antebellum: devastation monthly +" + monthly
				+ SAWLog.devastationTotal() + ".");
	}

	/**
	 * A war saved on the old 500-point bar, or before the later interest points,
	 * still has the old stage list. Rebuild the markers and mark the ones already passed,
	 * without firing them again.
	 */
	public void adoptInterestStages() {
		EventStageData end = getDataFor(Stage.FINAL);
		EventStageData donn = getDataFor(Stage.DONN);
		EventStageData hanan = getDataFor(Stage.LEVEL_2);
		EventStageData derinkuyu = getDataFor(Stage.LEVEL_4);
		if (getMaxProgress() == PROGRESS_MAX
				&& getDataFor(Stage.EPIPHANY) != null
				&& donn != null
				&& donn.progress == SAWDevastationThresholds.DONN_PIRATES
				&& getDataFor(Stage.QARAS) != null
				&& hanan != null
				&& hanan.iconSize == StageIconSize.LARGE
				&& getDataFor(Stage.KANNI) != null
				&& derinkuyu != null
				&& derinkuyu.iconSize == StageIconSize.SMALL
				&& getDataFor(Stage.PORT_TSE) != null
				&& getDataFor(Stage.KANTA) != null
				&& getDataFor(Stage.NACHIKETA) != null
				&& end != null
				&& end.progress == PROGRESS_MAX) {
			return;
		}
		int saved = getProgress();
		setMaxProgress(PROGRESS_MAX);
		setupStages();
		for (EventStageData stage : stages) {
			if (stage.progress <= saved) stage.wasEverReached = true;
		}
	}

	@Override
	protected void notifyEnded() {
		super.notifyEnded();
		Global.getSector().getMemoryWithoutUpdate().unset(KEY);
	}

	@Override
	public void setProgress(int progress) {
		int before = getProgress();
		super.setProgress(progress);
		SAWMapEffects.applyThresholds(before, getProgress());
		if (getProgress() >= PROGRESS_MAX) SecondAIWar.endFromDevastation();
	}

	@Override
	protected void notifyStageReached(EventStageData stage) {
		int level = levelForProgress(getProgress());
		int prev = (int) Global.getSector().getMemoryWithoutUpdate().getFloat(MEM_LEVEL);
		if (level > prev) Global.getSector().getMemoryWithoutUpdate().set(MEM_LEVEL, level);
	}

	protected static int levelForProgress(int progress) {
		if (progress >= PROGRESS_MAX) return 6;
		if (progress >= PROGRESS_5) return 5;
		if (progress >= PROGRESS_4) return 4;
		if (progress >= PROGRESS_3) return 3;
		if (progress >= PROGRESS_2) return 2;
		if (progress >= PROGRESS_1) return 1;
		return 0;
	}

	@Override
	protected void addBulletPoints(TooltipMakerAPI info, ListInfoMode mode, boolean isUpdate, Color tc, float initPad) {
		if (addEventFactorBulletPoints(info, mode, isUpdate, tc, initPad)) {
			return;
		}
		if (isUpdate && getListInfoParam() instanceof EventStageData) {
			EventStageData esd = (EventStageData) getListInfoParam();
			String bullet = stageBullet(esd.id);
			if (bullet != null) info.addPara(bullet, tc, initPad);
			addDebugLine(info, esd.id, initPad);
		}
	}

	@Override
	public void addStageDescriptionText(TooltipMakerAPI info, float width, Object stageId) {
		EventStageData stage = getDataFor(stageId);
		if (stage == null) return;
		if (isStageActiveAndLast(stageId)) {
			addStageDesc(info, stageId, 0f);
		}
	}

	/**
	 * Same layout as BaseEventIntel, except the monthly and one-time factor tables sit
	 * under the current stage text, and the interest-point list follows those tables.
	 */
	@Override
	public void createLargeDescription(CustomPanelAPI panel, float width, float height) {
		float opad = 10f;
		uiWidth = width;

		TooltipMakerAPI main = panel.createUIElement(width, height, true);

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

		float barW = getBarWidth();
		float factorWidth = (barW - opad) / 2f;

		if (withMonthlyFactors() != withOneTimeFactors()) {
			factorWidth = (int) (barW * 0.6f);
		}

		TooltipMakerAPI mFac = main.beginSubTooltip(factorWidth);

		Color c = getFactionForUIColors().getBaseUIColor();
		Color bg = getFactionForUIColors().getDarkUIColor();
		mFac.addSectionHeading("Monthly factors", c, bg, Alignment.MID, opad).getPosition().setXAlignOffset(0);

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

		TooltipMakerAPI oFac = main.beginSubTooltip(factorWidth);

		oFac.addSectionHeading("Recent one-time factors", c, bg, Alignment.MID, opad).getPosition().setXAlignOffset(0);

		oFac.beginTable2(getFactionForUIColors(), 20f, false, false,
				"One-time factors", factorWidth - strW - 3,
				"Progress", strW);

		List<EventFactor> reversed = new ArrayList<EventFactor>(factors);
		Collections.reverse(reversed);
		for (EventFactor factor : reversed) {
			if (!factor.isOneTime()) continue;
			if (!factor.shouldShow(this)) continue;

			String desc = factor.getDesc(this);
			if (desc != null) {
				oFac.addRowWithGlow(Alignment.LMID, factor.getDescColor(this), desc,
						Alignment.RMID, factor.getProgressColor(this), factor.getProgressStr(this));
				TooltipCreator t = factor.getMainRowTooltip(this);
				if (t != null) {
					oFac.addTooltipToAddedRow(t, TooltipLocation.LEFT);
				}
			}
			factor.addExtraRows(oFac, this);
		}

		oFac.addTable("None", -1, opad);
		oFac.getPrev().getPosition().setXAlignOffset(-5);
		main.endSubTooltip();

		float factorHeight = Math.max(mFac.getHeightSoFar(), oFac.getHeightSoFar());
		mFac.getPosition().setHeight(factorHeight);
		oFac.getPosition().setHeight(factorHeight);
		mFac.setHeightSoFar(factorHeight);
		oFac.setHeightSoFar(factorHeight);

		if (withMonthlyFactors() && withOneTimeFactors()) {
			main.addCustom(mFac, opad * 2f);
			main.addCustomDoNotSetPosition(oFac).getPosition().rightOfTop(mFac, opad);
		} else if (withMonthlyFactors()) {
			main.addCustom(mFac, opad * 2f);
		} else if (withOneTimeFactors()) {
			main.addCustom(oFac, opad * 2f);
		}

		afterStageDescriptions(main);

		panel.addUIElement(main).inTL(0, 0);
	}

	/**
	 * The Askonia window only prints the current stage. The interest points have to be listed
	 * here, or the devastation intel still reads as that same window.
	 * Drawn under the monthly and one-time factor tables.
	 */
	@Override
	public void afterStageDescriptions(TooltipMakerAPI main) {
		float pad = 10f;
		main.addPara("Devastation runs from 0 to " + PROGRESS_MAX + ". Interest points:", pad);
		main.setBulletedListMode(com.fs.starfarer.api.impl.campaign.intel.BaseIntelPlugin.BULLET);
		for (EventStageData stage : stages) {
			if (stage.progress <= 0) continue;
			String name = stageInterest(stage.id);
			if (name == null) continue;
			String reached = stage.progress <= getProgress() ? "reached" : "not yet reached";
			main.addPara(stage.progress + ": " + name + " (" + reached + ")", 3f);
		}
		main.setBulletedListMode(null);
		main.addPara("Note: about " + SAWDevastationThresholds.VANILLA_WHITE_PEACE_NOTE
				+ " devastation is roughly where vanilla is supposed to end with a white peace.",
				Misc.getGrayColor(), pad);
	}

	public void addStageDesc(TooltipMakerAPI info, Object stageId, float initPad) {
		if (stageId == Stage.START) {
			info.addPara("The war is young. Its battles are fought far from most worlds, and its costs are counted "
					+ "in ledgers rather than in graves.", initPad);
		} else if (stageId == Stage.EPIPHANY) {
			info.addPara("The uniforms are not quite so bright, and distant colonies have begun to feel the war. "
					+ "The effects of conflict are beginning to show themselves far from the main fleets.", initPad);
		} else if (stageId == Stage.LEVEL_1) {
			info.addPara("Hyperwave relays fall silent, convoys run late or not at all, and the casualty lists on the "
					+ "news-holos grow longer every week.", initPad);
		} else if (stageId == Stage.DONN) {
			info.addPara("The state of the frontier can be seen in faces - no longer so sure of tomorrow, but grim "
					+ "and watchful. Quiet worlds that once sat outside the fighting now bargain with whoever can "
					+ "keep the raiders away.", initPad);
		} else if (stageId == Stage.LEVEL_2) {
			info.addPara("Raiders burn freighters in every lane. Shipyards work around the clock to replace losses, "
					+ "and worlds caught near the front learn to sleep in shelters.", initPad);
		} else if (stageId == Stage.QARAS) {
			info.addPara("Checkpoints and rumor spread through the outer colonies. Local authorities still speak of "
					+ "order, but the streets have begun to keep their own counsel.", initPad);
		} else if (stageId == Stage.LEVEL_3) {
			info.addPara("Whole systems have been stripped of fleets and stations. Refugees crowd the spaceports of "
					+ "neutral worlds, and once-loyal colonies quietly stop answering their masters' calls.", initPad);
			addWhitePeaceNote(info);
		} else if (stageId == Stage.KANNI) {
			info.addPara("Hired guns on remote concessions have stopped waiting for orders. Where pay has failed, "
					+ "the people with the guns are starting to decide who the world belongs to.", initPad);
		} else if (stageId == Stage.LEVEL_4) {
			info.addPara("Stations and mining habitats grow restless. Work crews speak of rebellion, and the fleets "
					+ "that once held them in place are thinner every week.", initPad);
			addWhitePeaceNote(info);
		} else if (stageId == Stage.PORT_TSE) {
			info.addPara("Hired guns on a company station have stopped waiting for the next contract. Where the war "
					+ "has thinned the old garrison, the people with the guns are starting to decide who the docks "
					+ "belong to.", initPad);
		} else if (stageId == Stage.KANTA) {
			info.addPara("Raiders no longer wait on the edge of the war. Whole fleets move against worlds that still "
					+ "thought themselves defended.", initPad);
		} else if (stageId == Stage.NACHIKETA) {
			info.addPara("Bombardment is no longer a threat held in reserve. Worlds that still had lights on their "
					+ "night sides learn what it is to go dark.", initPad);
		} else if (stageId == Stage.FINAL) {
			info.addPara("The Sector lies in ruin. Whoever wins will rule over ash, and the survivors are already "
					+ "asking what there is left to fight over.", initPad);
		}
		addDebugLine(info, stageId, 10f);
	}

	protected void addWhitePeaceNote(TooltipMakerAPI info) {
		info.addPara("Note: about " + SAWDevastationThresholds.VANILLA_WHITE_PEACE_NOTE
				+ " devastation is roughly where vanilla is supposed to end with a white peace.",
				10f);
	}

	protected String stageBullet(Object stageId) {
		if (stageId == Stage.EPIPHANY) {
			return "The war is beginning to reach worlds that had stayed clear of it.";
		} else if (stageId == Stage.LEVEL_1) {
			return "The war is beginning to leave its mark on the Sector.";
		} else if (stageId == Stage.DONN) {
			return "Order on the frontier is starting to fray.";
		} else if (stageId == Stage.LEVEL_2) {
			return "Losses to fleets, convoys and worlds are mounting.";
		} else if (stageId == Stage.QARAS) {
			return "Unrest is beginning to show on the outer colonies.";
		} else if (stageId == Stage.LEVEL_3) {
			return "Devastation is spreading across the core worlds.";
		} else if (stageId == Stage.KANNI) {
			return "Frontier worlds are starting to fall to whoever can hold them.";
		} else if (stageId == Stage.LEVEL_4) {
			return "Stations and mining habitats are turning against their masters.";
		} else if (stageId == Stage.PORT_TSE) {
			return "A frontier station is falling to whoever can hold it.";
		} else if (stageId == Stage.KANTA) {
			return "Raider fleets are moving against defended worlds.";
		} else if (stageId == Stage.NACHIKETA) {
			return "Bombardment is spreading to worlds that had kept their lights on.";
		} else if (stageId == Stage.FINAL) {
			return "The Sector lies in ruin.";
		}
		return null;
	}

	protected String stageInterest(Object stageId) {
		if (stageId == Stage.EPIPHANY) return "Epiphany taken by the Pathers";
		if (stageId == Stage.LEVEL_1) return "Garnir becomes pirate owned";
		if (stageId == Stage.DONN) return "Donn becomes pirate owned";
		if (stageId == Stage.LEVEL_2) return "Hanan Pacha and Killa destroyed";
		if (stageId == Stage.QARAS) return "Qaras unrest";
		if (stageId == Stage.LEVEL_3) return "War drags on; Artemisia Sun steps down";
		if (stageId == Stage.KANNI) return "Kanni becomes pirate owned";
		if (stageId == Stage.LEVEL_4) return "Derinkuyu Mining Station unrest and rebellion";
		if (stageId == Stage.PORT_TSE) return "Port Tse taken over by mercenaries";
		if (stageId == Stage.KANTA) return "Kanta invades Tibicena";
		if (stageId == Stage.NACHIKETA) return "Nachiketa bombing";
		if (stageId == Stage.FINAL) return "Eochu Bres attacked";
		return null;
	}

	protected String stageTitle(Object stageId) {
		if (stageId == Stage.START) return "Opening Moves";
		if (stageId == Stage.EPIPHANY) return "Spreading Unrest";
		if (stageId == Stage.LEVEL_1) return "First Losses";
		if (stageId == Stage.DONN) return "Fraying Order";
		if (stageId == Stage.LEVEL_2) return "Mounting Losses";
		if (stageId == Stage.QARAS) return "Outer Unrest";
		if (stageId == Stage.LEVEL_3) return "Widespread Destruction";
		if (stageId == Stage.KANNI) return "Hired Guns";
		if (stageId == Stage.LEVEL_4) return "Station Rebellion";
		if (stageId == Stage.PORT_TSE) return "Mercenary Takeover";
		if (stageId == Stage.KANTA) return "Raider Fleets";
		if (stageId == Stage.NACHIKETA) return "Spreading Bombardment";
		if (stageId == Stage.FINAL) return "Ruin";
		return null;
	}

	/** Temporary playtest line. Remove these descriptions once the real event text is written. */
	protected String debugLine(Object stageId) {
		if (stageId == Stage.EPIPHANY) {
			return "TEMPORARY DEBUG, remove later: Epiphany is taken by the Pathers here!";
		} else if (stageId == Stage.LEVEL_1) {
			return "TEMPORARY DEBUG, remove later: Garnir becomes pirate owned here!";
		} else if (stageId == Stage.DONN) {
			return "TEMPORARY DEBUG, remove later: Donn becomes pirate owned here!";
		} else if (stageId == Stage.LEVEL_2) {
			return "TEMPORARY DEBUG, remove later: Hanan Pacha and Killa are destroyed here!";
		} else if (stageId == Stage.QARAS) {
			return "TEMPORARY DEBUG, remove later: Qaras unrest here!";
		} else if (stageId == Stage.LEVEL_3) {
			return "TEMPORARY DEBUG, remove later: The war drags on and Artemisia Sun steps down here!";
		} else if (stageId == Stage.KANNI) {
			return "TEMPORARY DEBUG, remove later: Kanni becomes pirate owned here!";
		} else if (stageId == Stage.LEVEL_4) {
			return "TEMPORARY DEBUG, remove later: Derinkuyu Mining Station unrest and rebellion here!";
		} else if (stageId == Stage.PORT_TSE) {
			return "TEMPORARY DEBUG, remove later: Port Tse is taken over by mercenaries here!";
		} else if (stageId == Stage.KANTA) {
			return "TEMPORARY DEBUG, remove later: Kanta invades Tibicena here!";
		} else if (stageId == Stage.NACHIKETA) {
			return "TEMPORARY DEBUG, remove later: Nachiketa bombing here!";
		} else if (stageId == Stage.FINAL) {
			return "TEMPORARY DEBUG, remove later: Eochu Bres is attacked here!";
		}
		return null;
	}

	protected void addDebugLine(TooltipMakerAPI info, Object stageId, float pad) {
		String line = debugLine(stageId);
		if (line != null) info.addPara(line, Misc.getGrayColor(), pad);
	}

	@Override
	public TooltipCreator getStageTooltipImpl(Object stageId) {
		final EventStageData esd = getDataFor(stageId);
		if (esd == null) return null;
		return new BaseFactorTooltip() {
			@Override
			public void createTooltip(TooltipMakerAPI tooltip, boolean expanded, Object tooltipParam) {
				float opad = 10f;
				String title = stageTitle(esd.id);
				if (title != null) tooltip.addTitle(title);
				addStageDesc(tooltip, esd.id, opad);
				esd.addProgressReq(tooltip, opad);
			}
		};
	}

	@Override
	public TooltipCreator getBarTooltip() {
		return new BaseFactorTooltip() {
			@Override
			public void createTooltip(TooltipMakerAPI tooltip, boolean expanded, Object tooltipParam) {
				float opad = 10f;
				tooltip.addPara("Event progress: %s out of %s points.", 0f, Misc.getHighlightColor(),
						"" + getProgress(), "" + getMaxProgress());
				int monthly = getMonthlyProgress();
				String monthlyText = monthly > 0 ? "+" + monthly : "" + monthly;
				tooltip.addPara("Projected monthly progress: %s points.", opad, getProgressColor(monthly), monthlyText);
				tooltip.addPara("This devastation bar runs from 0 to " + PROGRESS_MAX
						+ ". Interest points are listed under the monthly and one-time factors.", opad);
			}
		};
	}

	@Override
	protected String getStageLabel(Object stageId) {
		EventStageData stage = getDataFor(stageId);
		if (stage == null || stage.progress <= 0) return null;
		return "" + stage.progress;
	}

	@Override
	public String getIcon() {
		return Global.getSettings().getSpriteName("events", "sd_devastation");
	}

	@Override
	protected String getStageIconImpl(Object stageId) {
		EventStageData esd = getDataFor(stageId);
		if (esd == null) return null;
		return Global.getSettings().getSpriteName("events", "sd_devastation_" + stageIconKey((Stage) esd.id));
	}

	protected static String stageIconKey(Stage stage) {
		if (stage == Stage.EPIPHANY || stage == Stage.DONN) return Stage.LEVEL_1.name();
		if (stage == Stage.QARAS) return Stage.LEVEL_2.name();
		if (stage == Stage.KANNI) return Stage.LEVEL_3.name();
		if (stage == Stage.PORT_TSE || stage == Stage.KANTA || stage == Stage.NACHIKETA) return Stage.LEVEL_4.name();
		return stage.name();
	}

	@Override
	public Color getBarColor() {
		return Misc.interpolateColor(Misc.getNegativeHighlightColor(), Color.black, 0.25f);
	}

	@Override
	public boolean isEventProgressANegativeThingForThePlayer() {
		return true;
	}

	@Override
	protected String getName() {
		return "Second AI War - Devastation";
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
	public boolean withMonthlyFactors() {
		return true;
	}

	@Override
	protected String getSoundForOneTimeFactorUpdate(EventFactor factor) {
		return null;
	}
}
