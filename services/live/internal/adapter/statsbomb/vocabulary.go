// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package statsbomb

import "github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"

// vocabulary maps the lowercase names of the Open Data to ours. It goes by the
// name because the ids of the specification are not those of the files: 5 is a
// yellow card there and a red one here.
// https://github.com/statsbomb/open-data/blob/master/doc/Open%20Data%20Events%20v4.0.0.pdf
type vocabulary[T ~string] map[string]T

var bodyParts = vocabulary[domain.BodyPart]{
	"head":       domain.BodyPartHead,
	"left foot":  domain.BodyPartLeftFoot,
	"right foot": domain.BodyPartRightFoot,
	"left hand":  domain.BodyPartLeftHand,
	"right hand": domain.BodyPartRightHand,
	"both hands": domain.BodyPartBothHands,
	"chest":      domain.BodyPartChest,
	"keeper arm": domain.BodyPartKeeperArm,
	"drop kick":  domain.BodyPartDropKick,
	"no touch":   domain.BodyPartNoTouch,
	"other":      domain.BodyPartOther,
}

var passHeights = vocabulary[domain.PassHeight]{
	"ground pass": domain.PassHeightGround,
	"low pass":    domain.PassHeightLow,
	"high pass":   domain.PassHeightHigh,
}

var passTypes = vocabulary[domain.PassType]{
	"corner":       domain.PassTypeCorner,
	"free kick":    domain.PassTypeFreeKick,
	"goal kick":    domain.PassTypeGoalKick,
	"interception": domain.PassTypeInterception,
	"kick off":     domain.PassTypeKickOff,
	"recovery":     domain.PassTypeRecovery,
	"throw-in":     domain.PassTypeThrowIn,
}

var passOutcomes = vocabulary[domain.PassOutcome]{
	"incomplete":       domain.PassOutcomeIncomplete,
	"injury clearance": domain.PassOutcomeInjuryClearance,
	"out":              domain.PassOutcomeOut,
	"unknown":          domain.PassOutcomeUnknown,
	"pass offside":     domain.PassOutcomeOffside,
}

var passTechniques = vocabulary[domain.PassTechnique]{
	"inswinging":   domain.PassTechniqueInswinging,
	"outswinging":  domain.PassTechniqueOutswinging,
	"straight":     domain.PassTechniqueStraight,
	"through ball": domain.PassTechniqueThroughBall,
}

var receiptOutcomes = vocabulary[domain.ReceiptOutcome]{
	"incomplete": domain.ReceiptIncomplete,
}

var shotTypes = vocabulary[domain.ShotType]{
	"corner":    domain.ShotTypeCorner,
	"free kick": domain.ShotTypeFreeKick,
	"open play": domain.ShotTypeOpenPlay,
	"penalty":   domain.ShotTypePenalty,
	"kick off":  domain.ShotTypeKickOff,
}

var shotOutcomes = vocabulary[domain.ShotOutcome]{
	"blocked":          domain.ShotBlocked,
	"goal":             domain.ShotGoal,
	"post":             domain.ShotPost,
	"saved":            domain.ShotSaved,
	"wayward":          domain.ShotWayward,
	"saved off target": domain.ShotSavedOffTarget,
	"saved to post":    domain.ShotSavedToPost,
	"off t":            domain.ShotOffTarget,
	"saved off t":      domain.ShotSavedOffTarget,
}

var shotTechniques = vocabulary[domain.ShotTechnique]{
	"backheel":      domain.ShotTechniqueBackheel,
	"diving header": domain.ShotTechniqueDivingHeader,
	"half volley":   domain.ShotTechniqueHalfVolley,
	"lob":           domain.ShotTechniqueLob,
	"normal":        domain.ShotTechniqueNormal,
	"overhead kick": domain.ShotTechniqueOverheadKick,
	"volley":        domain.ShotTechniqueVolley,
}

var dribbleOutcomes = vocabulary[domain.DribbleOutcome]{
	"complete":   domain.DribbleComplete,
	"incomplete": domain.DribbleIncomplete,
}

var duelTypes = vocabulary[domain.DuelType]{
	"aerial lost": domain.DuelAerialLost,
	"tackle":      domain.DuelTackle,
}

var challengeOutcomes = vocabulary[domain.ChallengeOutcome]{
	"lost":            domain.ChallengeLost,
	"lost in play":    domain.ChallengeLostInPlay,
	"lost out":        domain.ChallengeLostOut,
	"success":         domain.ChallengeSuccess,
	"success in play": domain.ChallengeSuccessInPlay,
	"success out":     domain.ChallengeSuccessOut,
	"won":             domain.ChallengeWon,
}

var fiftyFiftyOutcomes = vocabulary[domain.FiftyFiftyOutcome]{
	"lost":                  domain.FiftyFiftyLost,
	"won":                   domain.FiftyFiftyWon,
	"success to team":       domain.FiftyFiftySuccessToTeam,
	"success to opposition": domain.FiftyFiftySuccessToOpposition,
}

var cards = vocabulary[domain.Card]{
	"yellow card":   domain.CardYellow,
	"second yellow": domain.CardSecondYellow,
	"red card":      domain.CardRed,
}

var foulTypes = vocabulary[domain.FoulType]{
	"backpass pick":  domain.FoulBackpassPick,
	"dangerous play": domain.FoulDangerousPlay,
	"dive":           domain.FoulDive,
	"foul out":       domain.FoulFoulOut,
	"handball":       domain.FoulHandball,
	"6 seconds":      domain.FoulSixSeconds,
}

var goalkeeperActions = vocabulary[domain.GoalkeeperAction]{
	"collected":             domain.GoalkeeperCollected,
	"goal conceded":         domain.GoalkeeperGoalConceded,
	"keeper sweeper":        domain.GoalkeeperKeeperSweeper,
	"penalty conceded":      domain.GoalkeeperPenaltyConceded,
	"penalty saved":         domain.GoalkeeperPenaltySaved,
	"penalty saved to post": domain.GoalkeeperPenaltySavedToPost,
	"punch":                 domain.GoalkeeperPunch,
	"save":                  domain.GoalkeeperSave,
	"saved to post":         domain.GoalkeeperSavedToPost,
	"shot faced":            domain.GoalkeeperShotFaced,
	"shot saved":            domain.GoalkeeperShotSaved,
	"shot saved off target": domain.GoalkeeperShotSavedOffTarget,
	"shot saved to post":    domain.GoalkeeperShotSavedToPost,
	"smother":               domain.GoalkeeperSmother,
	"shot saved off t":      domain.GoalkeeperShotSavedOffTarget,
}

var goalkeeperOutcomes = vocabulary[domain.GoalkeeperOutcome]{
	"claim":           domain.GoalkeeperOutcomeClaim,
	"clear":           domain.GoalkeeperOutcomeClear,
	"collected twice": domain.GoalkeeperOutcomeCollectedTwice,
	"fail":            domain.GoalkeeperOutcomeFail,
	"in play":         domain.GoalkeeperOutcomeInPlay,
	"in play danger":  domain.GoalkeeperOutcomeInPlayDanger,
	"in play safe":    domain.GoalkeeperOutcomeInPlaySafe,
	"lost":            domain.GoalkeeperOutcomeLost,
	"lost in play":    domain.GoalkeeperOutcomeLostInPlay,
	"lost out":        domain.GoalkeeperOutcomeLostOut,
	"no touch":        domain.GoalkeeperOutcomeNoTouch,
	"punched out":     domain.GoalkeeperOutcomePunchedOut,
	"saved twice":     domain.GoalkeeperOutcomeSavedTwice,
	"success":         domain.GoalkeeperOutcomeSuccess,
	"success in play": domain.GoalkeeperOutcomeSuccessInPlay,
	"success out":     domain.GoalkeeperOutcomeSuccessOut,
	"touched in":      domain.GoalkeeperOutcomeTouchedIn,
	"touched out":     domain.GoalkeeperOutcomeTouchedOut,
	"won":             domain.GoalkeeperOutcomeWon,
}

var goalkeeperStances = vocabulary[domain.GoalkeeperStance]{
	"moving": domain.GoalkeeperStanceMoving,
	"prone":  domain.GoalkeeperStanceProne,
	"set":    domain.GoalkeeperStanceSet,
}

var goalkeeperTechniques = vocabulary[domain.GoalkeeperTechnique]{
	"diving":   domain.GoalkeeperTechniqueDiving,
	"standing": domain.GoalkeeperTechniqueStanding,
}

var substitutionReasons = vocabulary[domain.SubstitutionReason]{
	"injury":   domain.SubstitutionInjury,
	"tactical": domain.SubstitutionTactical,
}

var playerPositions = vocabulary[domain.PlayerPosition]{
	"goalkeeper":                domain.PositionGoalkeeper,
	"right back":                domain.PositionRightBack,
	"right center back":         domain.PositionRightCenterBack,
	"center back":               domain.PositionCenterBack,
	"left center back":          domain.PositionLeftCenterBack,
	"left back":                 domain.PositionLeftBack,
	"right wing back":           domain.PositionRightWingBack,
	"left wing back":            domain.PositionLeftWingBack,
	"right defensive midfield":  domain.PositionRightDefensiveMidfield,
	"center defensive midfield": domain.PositionCenterDefensiveMidfield,
	"left defensive midfield":   domain.PositionLeftDefensiveMidfield,
	"right midfield":            domain.PositionRightMidfield,
	"right center midfield":     domain.PositionRightCenterMidfield,
	"center midfield":           domain.PositionCenterMidfield,
	"left center midfield":      domain.PositionLeftCenterMidfield,
	"left midfield":             domain.PositionLeftMidfield,
	"right wing":                domain.PositionRightWing,
	"right attacking midfield":  domain.PositionRightAttackingMidfield,
	"center attacking midfield": domain.PositionCenterAttackingMidfield,
	"left attacking midfield":   domain.PositionLeftAttackingMidfield,
	"left wing":                 domain.PositionLeftWing,
	"right center forward":      domain.PositionRightCenterForward,
	"center forward":            domain.PositionCenterForward,
	"left center forward":       domain.PositionLeftCenterForward,
	"secondary striker":         domain.PositionSecondaryStriker,
	"striker":                   domain.PositionCenterForward,
}
