package antebellum.intel.saw;

import java.util.List;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.JumpPointAPI;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.StarSystemAPI;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.util.Misc;

import org.lwjgl.util.vector.Vector2f;

/**
 * Hyperspace gather used by multi-fleet war missions.
 * Prefer the fringe hyperspace jump into the target system closest to the destination.
 * If none exists, use the system hyperspace anchor, then an in-system fringe jump.
 * Star and gas-giant anchors are skipped.
 */
public class SAWHyperspaceGather {

	/** After every living fleet is at the gather point, the force waits this long to form up. */
	public static final float WAIT_DAYS = SAWInvasionMission.GATHER_WAIT_DAYS;
	/**
	 * The gather clock starts when the first living fleet arrives. After this many days the
	 * arrived force enters even if some fleets are still missing.
	 */
	public static final float TIME_LIMIT_DAYS = SAWInvasionMission.GATHER_TIME_LIMIT_DAYS;
	/** Hyperspace arrival uses the same wide range as a commerce-raid jump wait. */
	public static final float RANGE = SAWInvasionMission.GATHER_RANGE;

	private SAWHyperspaceGather() {
	}

	public static SectorEntityToken pick(MarketAPI target) {
		if (target == null) return null;
		Vector2f hyper = target.getLocationInHyperspace();
		if (hyper == null && target.getPrimaryEntity() != null) {
			hyper = target.getPrimaryEntity().getLocationInHyperspace();
		}
		return pick(target.getPrimaryEntity(), hyper, targetSystem(target));
	}

	public static SectorEntityToken pick(SectorEntityToken place) {
		if (place == null) return null;
		StarSystemAPI system = systemOf(place);
		return pick(place, hyperLocation(place, system), system);
	}

	protected static SectorEntityToken pick(SectorEntityToken place, Vector2f hyperLoc, StarSystemAPI system) {
		SectorEntityToken hyper = closestHyperJump(system, hyperLoc);
		if (hyper != null) return hyper;
		if (system != null && system.getHyperspaceAnchor() != null) return system.getHyperspaceAnchor();
		return closestInSystemJump(system, place);
	}

	public static boolean fleetAtGather(CampaignFleetAPI fleet, SectorEntityToken gather, float holdMargin) {
		if (fleet == null || gather == null || gather.getContainingLocation() == null) return false;
		if (fleet.getContainingLocation() != gather.getContainingLocation()) return false;
		float reach = gather.getRadius() + fleet.getRadius() + holdMargin;
		if (gather.isInHyperspace()) reach = Math.max(reach, RANGE);
		return Misc.getDistance(fleet, gather) <= reach;
	}

	public static String name(SectorEntityToken gather) {
		if (gather == null) return "the gather point";
		if (gather.getName() != null && gather.getName().length() > 0) return gather.getName();
		return gather.getId() != null ? gather.getId() : "the gather point";
	}

	protected static StarSystemAPI targetSystem(MarketAPI target) {
		if (target == null) return null;
		if (target.getStarSystem() != null) return target.getStarSystem();
		return systemOf(target.getPrimaryEntity());
	}

	protected static StarSystemAPI systemOf(SectorEntityToken place) {
		if (place == null) return null;
		if (place.getStarSystem() != null) return place.getStarSystem();
		if (place.getContainingLocation() instanceof StarSystemAPI) {
			return (StarSystemAPI) place.getContainingLocation();
		}
		return null;
	}

	protected static Vector2f hyperLocation(SectorEntityToken place, StarSystemAPI system) {
		if (place != null && place.getLocationInHyperspace() != null) return place.getLocationInHyperspace();
		if (system != null && system.getLocation() != null) return system.getLocation();
		return null;
	}

	protected static SectorEntityToken closestHyperJump(StarSystemAPI system, Vector2f hyperLoc) {
		if (system == null) return null;
		LocationAPI hyper = Global.getSector().getHyperspace();
		if (hyper == null) return null;
		List<SectorEntityToken> jumps = hyper.getJumpPoints();
		if (jumps == null) return null;
		SectorEntityToken best = null;
		float bestDist = Float.MAX_VALUE;
		for (int i = 0; i < jumps.size(); i++) {
			SectorEntityToken jump = jumps.get(i);
			if (!isFringeJump(jump) || !hyperJumpLeadsTo(jump, system)) continue;
			float dist = hyperDistance(jump, hyperLoc);
			if (best == null || dist < bestDist) {
				best = jump;
				bestDist = dist;
			}
		}
		return best;
	}

	protected static SectorEntityToken closestInSystemJump(StarSystemAPI system, SectorEntityToken place) {
		if (system == null) return null;
		List<SectorEntityToken> jumps = system.getJumpPoints();
		if (jumps == null) return null;
		SectorEntityToken best = null;
		float bestDist = Float.MAX_VALUE;
		for (int i = 0; i < jumps.size(); i++) {
			SectorEntityToken jump = jumps.get(i);
			if (!isFringeJump(jump) || jump.getContainingLocation() != system) continue;
			float dist = place != null ? Misc.getDistance(jump, place) : 0f;
			if (best == null || dist < bestDist) {
				best = jump;
				bestDist = dist;
			}
		}
		return best;
	}

	protected static boolean hyperJumpLeadsTo(SectorEntityToken jump, StarSystemAPI system) {
		if (!(jump instanceof JumpPointAPI) || system == null) return false;
		JumpPointAPI point = (JumpPointAPI) jump;
		if (point.getDestinationStarSystem() == system) return true;
		List<JumpPointAPI.JumpDestination> destinations = point.getDestinations();
		if (destinations == null) return false;
		for (int i = 0; i < destinations.size(); i++) {
			JumpPointAPI.JumpDestination destination = destinations.get(i);
			if (destination == null || destination.getDestination() == null) continue;
			if (destination.getDestination().getContainingLocation() == system) return true;
		}
		return false;
	}

	protected static boolean isFringeJump(SectorEntityToken jump) {
		if (!(jump instanceof JumpPointAPI)) return false;
		JumpPointAPI point = (JumpPointAPI) jump;
		return !point.isStarAnchor() && !point.isGasGiantAnchor();
	}

	protected static float hyperDistance(SectorEntityToken jump, Vector2f hyperLoc) {
		if (jump == null || jump.getLocation() == null) return Float.MAX_VALUE;
		if (hyperLoc == null) return 0f;
		return Misc.getDistance(jump.getLocation(), hyperLoc);
	}
}
