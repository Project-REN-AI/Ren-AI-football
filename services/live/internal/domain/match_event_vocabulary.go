// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package domain

// MatchEventType is what happened in a MatchEvent.
type MatchEventType string

// The values of MatchEventType.
const (
	EventPass            MatchEventType = "PASS"
	EventBallReceipt     MatchEventType = "BALL_RECEIPT"
	EventCarry           MatchEventType = "CARRY"
	EventDribble         MatchEventType = "DRIBBLE"
	EventDribbledPast    MatchEventType = "DRIBBLED_PAST"
	EventShot            MatchEventType = "SHOT"
	EventGoalkeeper      MatchEventType = "GOALKEEPER"
	EventBlock           MatchEventType = "BLOCK"
	EventInterception    MatchEventType = "INTERCEPTION"
	EventClearance       MatchEventType = "CLEARANCE"
	EventBallRecovery    MatchEventType = "BALL_RECOVERY"
	EventDuel            MatchEventType = "DUEL"
	EventFiftyFifty      MatchEventType = "FIFTY_FIFTY"
	EventPressure        MatchEventType = "PRESSURE"
	EventShield          MatchEventType = "SHIELD"
	EventMiscontrol      MatchEventType = "MISCONTROL"
	EventDispossessed    MatchEventType = "DISPOSSESSED"
	EventError           MatchEventType = "ERROR"
	EventFoulCommitted   MatchEventType = "FOUL_COMMITTED"
	EventFoulWon         MatchEventType = "FOUL_WON"
	EventOffside         MatchEventType = "OFFSIDE"
	EventBadBehaviour    MatchEventType = "BAD_BEHAVIOUR"
	EventOwnGoalAgainst  MatchEventType = "OWN_GOAL_AGAINST"
	EventOwnGoalFor      MatchEventType = "OWN_GOAL_FOR"
	EventSubstitution    MatchEventType = "SUBSTITUTION"
	EventPlayerOff       MatchEventType = "PLAYER_OFF"
	EventPlayerOn        MatchEventType = "PLAYER_ON"
	EventStartingXi      MatchEventType = "STARTING_XI"
	EventTacticalShift   MatchEventType = "TACTICAL_SHIFT"
	EventPeriodStart     MatchEventType = "PERIOD_START"
	EventPeriodEnd       MatchEventType = "PERIOD_END"
	EventInjuryStoppage  MatchEventType = "INJURY_STOPPAGE"
	EventRefereeBallDrop MatchEventType = "REFEREE_BALL_DROP"
	EventCameraOn        MatchEventType = "CAMERA_ON"
	EventCameraOff       MatchEventType = "CAMERA_OFF"
)

// Side is the Team of a MatchEvent, by its side in the Match.
type Side string

// The values of Side.
const (
	SideHome Side = "HOME"
	SideAway Side = "AWAY"
)

// BodyPart is the part of the body that touched the ball.
type BodyPart string

// The values of BodyPart.
const (
	BodyPartHead      BodyPart = "HEAD"
	BodyPartLeftFoot  BodyPart = "LEFT_FOOT"
	BodyPartRightFoot BodyPart = "RIGHT_FOOT"
	BodyPartLeftHand  BodyPart = "LEFT_HAND"
	BodyPartRightHand BodyPart = "RIGHT_HAND"
	BodyPartBothHands BodyPart = "BOTH_HANDS"
	BodyPartChest     BodyPart = "CHEST"
	BodyPartKeeperArm BodyPart = "KEEPER_ARM"
	BodyPartDropKick  BodyPart = "DROP_KICK"
	BodyPartNoTouch   BodyPart = "NO_TOUCH"
	BodyPartOther     BodyPart = "OTHER"
)

// PassHeight is how high a pass went.
type PassHeight string

// The values of PassHeight.
const (
	PassHeightGround PassHeight = "GROUND"
	PassHeightLow    PassHeight = "LOW"
	PassHeightHigh   PassHeight = "HIGH"
)

// PassType is how a pass that is not from open play started.
type PassType string

// The values of PassType.
const (
	PassTypeCorner       PassType = "CORNER"
	PassTypeFreeKick     PassType = "FREE_KICK"
	PassTypeGoalKick     PassType = "GOAL_KICK"
	PassTypeInterception PassType = "INTERCEPTION"
	PassTypeKickOff      PassType = "KICK_OFF"
	PassTypeRecovery     PassType = "RECOVERY"
	PassTypeThrowIn      PassType = "THROW_IN"
)

// PassOutcome is how a pass that reached no teammate ended.
type PassOutcome string

// The values of PassOutcome.
const (
	PassOutcomeIncomplete      PassOutcome = "INCOMPLETE"
	PassOutcomeInjuryClearance PassOutcome = "INJURY_CLEARANCE"
	PassOutcomeOut             PassOutcome = "OUT"
	PassOutcomeOffside         PassOutcome = "OFFSIDE"
	PassOutcomeUnknown         PassOutcome = "UNKNOWN"
)

// PassTechnique is how the ball of a pass travelled.
type PassTechnique string

// The values of PassTechnique.
const (
	PassTechniqueInswinging  PassTechnique = "INSWINGING"
	PassTechniqueOutswinging PassTechnique = "OUTSWINGING"
	PassTechniqueStraight    PassTechnique = "STRAIGHT"
	PassTechniqueThroughBall PassTechnique = "THROUGH_BALL"
)

// ReceiptOutcome is how a receipt that failed ended.
type ReceiptOutcome string

// The values of ReceiptOutcome.
const (
	ReceiptIncomplete ReceiptOutcome = "INCOMPLETE"
)

// ShotType is how a shot started.
type ShotType string

// The values of ShotType.
const (
	ShotTypeCorner   ShotType = "CORNER"
	ShotTypeFreeKick ShotType = "FREE_KICK"
	ShotTypeOpenPlay ShotType = "OPEN_PLAY"
	ShotTypePenalty  ShotType = "PENALTY"
	ShotTypeKickOff  ShotType = "KICK_OFF"
)

// ShotOutcome is how a shot ended.
type ShotOutcome string

// The values of ShotOutcome.
const (
	ShotBlocked        ShotOutcome = "BLOCKED"
	ShotGoal           ShotOutcome = "GOAL"
	ShotOffTarget      ShotOutcome = "OFF_TARGET"
	ShotPost           ShotOutcome = "POST"
	ShotSaved          ShotOutcome = "SAVED"
	ShotWayward        ShotOutcome = "WAYWARD"
	ShotSavedOffTarget ShotOutcome = "SAVED_OFF_TARGET"
	ShotSavedToPost    ShotOutcome = "SAVED_TO_POST"
)

// ShotTechnique is how a player struck a shot.
type ShotTechnique string

// The values of ShotTechnique.
const (
	ShotTechniqueBackheel     ShotTechnique = "BACKHEEL"
	ShotTechniqueDivingHeader ShotTechnique = "DIVING_HEADER"
	ShotTechniqueHalfVolley   ShotTechnique = "HALF_VOLLEY"
	ShotTechniqueLob          ShotTechnique = "LOB"
	ShotTechniqueNormal       ShotTechnique = "NORMAL"
	ShotTechniqueOverheadKick ShotTechnique = "OVERHEAD_KICK"
	ShotTechniqueVolley       ShotTechnique = "VOLLEY"
)

// DribbleOutcome is how a dribble ended.
type DribbleOutcome string

// The values of DribbleOutcome.
const (
	DribbleComplete   DribbleOutcome = "COMPLETE"
	DribbleIncomplete DribbleOutcome = "INCOMPLETE"
)

// DuelType is the kind of a duel.
type DuelType string

// The values of DuelType.
const (
	DuelAerialLost DuelType = "AERIAL_LOST"
	DuelTackle     DuelType = "TACKLE"
)

// ChallengeOutcome is how a duel or an interception ended.
type ChallengeOutcome string

// The values of ChallengeOutcome.
const (
	ChallengeLost          ChallengeOutcome = "LOST"
	ChallengeLostInPlay    ChallengeOutcome = "LOST_IN_PLAY"
	ChallengeLostOut       ChallengeOutcome = "LOST_OUT"
	ChallengeSuccess       ChallengeOutcome = "SUCCESS"
	ChallengeSuccessInPlay ChallengeOutcome = "SUCCESS_IN_PLAY"
	ChallengeSuccessOut    ChallengeOutcome = "SUCCESS_OUT"
	ChallengeWon           ChallengeOutcome = "WON"
)

// FiftyFiftyOutcome is how a 50/50 ended for the player.
type FiftyFiftyOutcome string

// The values of FiftyFiftyOutcome.
const (
	FiftyFiftyLost                FiftyFiftyOutcome = "LOST"
	FiftyFiftyWon                 FiftyFiftyOutcome = "WON"
	FiftyFiftySuccessToTeam       FiftyFiftyOutcome = "SUCCESS_TO_TEAM"
	FiftyFiftySuccessToOpposition FiftyFiftyOutcome = "SUCCESS_TO_OPPOSITION"
)

// Card is a card shown to a player.
type Card string

// The values of Card.
const (
	CardYellow       Card = "YELLOW"
	CardSecondYellow Card = "SECOND_YELLOW"
	CardRed          Card = "RED"
)

// FoulType is the infringement of a foul with a specific one.
type FoulType string

// The values of FoulType.
const (
	FoulSixSeconds    FoulType = "SIX_SECONDS"
	FoulBackpassPick  FoulType = "BACKPASS_PICK"
	FoulDangerousPlay FoulType = "DANGEROUS_PLAY"
	FoulDive          FoulType = "DIVE"
	FoulFoulOut       FoulType = "FOUL_OUT"
	FoulHandball      FoulType = "HANDBALL"
)

// GoalkeeperAction is what a goalkeeper did.
type GoalkeeperAction string

// The values of GoalkeeperAction.
const (
	GoalkeeperCollected          GoalkeeperAction = "COLLECTED"
	GoalkeeperGoalConceded       GoalkeeperAction = "GOAL_CONCEDED"
	GoalkeeperKeeperSweeper      GoalkeeperAction = "KEEPER_SWEEPER"
	GoalkeeperPenaltyConceded    GoalkeeperAction = "PENALTY_CONCEDED"
	GoalkeeperPenaltySaved       GoalkeeperAction = "PENALTY_SAVED"
	GoalkeeperPenaltySavedToPost GoalkeeperAction = "PENALTY_SAVED_TO_POST"
	GoalkeeperPunch              GoalkeeperAction = "PUNCH"
	GoalkeeperSave               GoalkeeperAction = "SAVE"
	GoalkeeperSavedToPost        GoalkeeperAction = "SAVED_TO_POST"
	GoalkeeperShotFaced          GoalkeeperAction = "SHOT_FACED"
	GoalkeeperShotSaved          GoalkeeperAction = "SHOT_SAVED"
	GoalkeeperShotSavedOffTarget GoalkeeperAction = "SHOT_SAVED_OFF_TARGET"
	GoalkeeperShotSavedToPost    GoalkeeperAction = "SHOT_SAVED_TO_POST"
	GoalkeeperSmother            GoalkeeperAction = "SMOTHER"
)

// GoalkeeperOutcome is how the action of a goalkeeper ended.
type GoalkeeperOutcome string

// The values of GoalkeeperOutcome.
const (
	GoalkeeperOutcomeClaim          GoalkeeperOutcome = "CLAIM"
	GoalkeeperOutcomeClear          GoalkeeperOutcome = "CLEAR"
	GoalkeeperOutcomeCollectedTwice GoalkeeperOutcome = "COLLECTED_TWICE"
	GoalkeeperOutcomeFail           GoalkeeperOutcome = "FAIL"
	GoalkeeperOutcomeInPlay         GoalkeeperOutcome = "IN_PLAY"
	GoalkeeperOutcomeInPlayDanger   GoalkeeperOutcome = "IN_PLAY_DANGER"
	GoalkeeperOutcomeInPlaySafe     GoalkeeperOutcome = "IN_PLAY_SAFE"
	GoalkeeperOutcomeLost           GoalkeeperOutcome = "LOST"
	GoalkeeperOutcomeLostInPlay     GoalkeeperOutcome = "LOST_IN_PLAY"
	GoalkeeperOutcomeLostOut        GoalkeeperOutcome = "LOST_OUT"
	GoalkeeperOutcomeNoTouch        GoalkeeperOutcome = "NO_TOUCH"
	GoalkeeperOutcomePunchedOut     GoalkeeperOutcome = "PUNCHED_OUT"
	GoalkeeperOutcomeSavedTwice     GoalkeeperOutcome = "SAVED_TWICE"
	GoalkeeperOutcomeSuccess        GoalkeeperOutcome = "SUCCESS"
	GoalkeeperOutcomeSuccessInPlay  GoalkeeperOutcome = "SUCCESS_IN_PLAY"
	GoalkeeperOutcomeSuccessOut     GoalkeeperOutcome = "SUCCESS_OUT"
	GoalkeeperOutcomeTouchedIn      GoalkeeperOutcome = "TOUCHED_IN"
	GoalkeeperOutcomeTouchedOut     GoalkeeperOutcome = "TOUCHED_OUT"
	GoalkeeperOutcomeWon            GoalkeeperOutcome = "WON"
)

// GoalkeeperStance is how a goalkeeper stood at the shot.
type GoalkeeperStance string

// The values of GoalkeeperStance.
const (
	GoalkeeperStanceMoving GoalkeeperStance = "MOVING"
	GoalkeeperStanceProne  GoalkeeperStance = "PRONE"
	GoalkeeperStanceSet    GoalkeeperStance = "SET"
)

// GoalkeeperTechnique is how a goalkeeper made a save.
type GoalkeeperTechnique string

// The values of GoalkeeperTechnique.
const (
	GoalkeeperTechniqueDiving   GoalkeeperTechnique = "DIVING"
	GoalkeeperTechniqueStanding GoalkeeperTechnique = "STANDING"
)

// SubstitutionReason is why a player was replaced.
type SubstitutionReason string

// The values of SubstitutionReason.
const (
	SubstitutionInjury   SubstitutionReason = "INJURY"
	SubstitutionTactical SubstitutionReason = "TACTICAL"
)

// PlayerPosition is the position of a player in the formation of the Team.
type PlayerPosition string

// The values of PlayerPosition.
const (
	PositionGoalkeeper              PlayerPosition = "GOALKEEPER"
	PositionRightBack               PlayerPosition = "RIGHT_BACK"
	PositionRightCenterBack         PlayerPosition = "RIGHT_CENTER_BACK"
	PositionCenterBack              PlayerPosition = "CENTER_BACK"
	PositionLeftCenterBack          PlayerPosition = "LEFT_CENTER_BACK"
	PositionLeftBack                PlayerPosition = "LEFT_BACK"
	PositionRightWingBack           PlayerPosition = "RIGHT_WING_BACK"
	PositionLeftWingBack            PlayerPosition = "LEFT_WING_BACK"
	PositionRightDefensiveMidfield  PlayerPosition = "RIGHT_DEFENSIVE_MIDFIELD"
	PositionCenterDefensiveMidfield PlayerPosition = "CENTER_DEFENSIVE_MIDFIELD"
	PositionLeftDefensiveMidfield   PlayerPosition = "LEFT_DEFENSIVE_MIDFIELD"
	PositionRightMidfield           PlayerPosition = "RIGHT_MIDFIELD"
	PositionRightCenterMidfield     PlayerPosition = "RIGHT_CENTER_MIDFIELD"
	PositionCenterMidfield          PlayerPosition = "CENTER_MIDFIELD"
	PositionLeftCenterMidfield      PlayerPosition = "LEFT_CENTER_MIDFIELD"
	PositionLeftMidfield            PlayerPosition = "LEFT_MIDFIELD"
	PositionRightWing               PlayerPosition = "RIGHT_WING"
	PositionRightAttackingMidfield  PlayerPosition = "RIGHT_ATTACKING_MIDFIELD"
	PositionCenterAttackingMidfield PlayerPosition = "CENTER_ATTACKING_MIDFIELD"
	PositionLeftAttackingMidfield   PlayerPosition = "LEFT_ATTACKING_MIDFIELD"
	PositionLeftWing                PlayerPosition = "LEFT_WING"
	PositionRightCenterForward      PlayerPosition = "RIGHT_CENTER_FORWARD"
	PositionCenterForward           PlayerPosition = "CENTER_FORWARD"
	PositionLeftCenterForward       PlayerPosition = "LEFT_CENTER_FORWARD"
	PositionSecondaryStriker        PlayerPosition = "SECONDARY_STRIKER"
)
