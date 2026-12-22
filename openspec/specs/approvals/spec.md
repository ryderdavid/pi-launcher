# approvals Specification

## Purpose

Defines how Pi asks for actions, which ones need the owner, how the owner decides, and how each action is carried out at most once. Ease of use is a requirement here: the owner is asked only when it matters, answers once, and Pi carries on.

## Requirements

### Requirement: Each action has a level set by the service
Every action SHALL have one of three levels: `direct` (done at once, with undo), `ask`, or `fingerprint`. The level SHALL be the strictest of the action's own level and the run's floor. Only an action with a working undo SHALL be `direct`. Pi SHALL NOT set, see as a choice, or change a level.

#### Scenario: Direct action
- **WHEN** Pi proposes only `list.add`, which is `direct`
- **THEN** the service does it at once, Pi gets the result in the same run, and no approval is created

#### Scenario: Role that may only propose
- **WHEN** a run whose floor is `ask` proposes a `direct` action
- **THEN** it becomes a pending approval

#### Scenario: Too many direct actions
- **WHEN** a run has done 20 direct actions and proposes another
- **THEN** that one asks

#### Scenario: Fingerprint missing
- **WHEN** a `fingerprint` action is approved without proof of a fingerprint
- **THEN** the service answers 403, does nothing, and the approval stays pending

### Requirement: The owner can change how often an action asks
The owner SHALL be able to set an action's level. The service SHALL refuse a level below the action's fixed minimum. Sending, spending and unlocking SHALL have a minimum of `ask` or stricter.

#### Scenario: Stop asking for this
- **WHEN** the owner sets an undoable action from `ask` to `direct`
- **THEN** the next proposal of that action is done at once

#### Scenario: Below the minimum
- **WHEN** the owner sets `outbox.append`, whose minimum is `ask`, to `direct`
- **THEN** the service refuses and the level is unchanged

### Requirement: Direct actions can be undone
The service SHALL record each direct action and offer undo for it. It SHALL undo an action at most once.

#### Scenario: Undo
- **WHEN** the owner undoes a `list.add`
- **THEN** that line is gone, the action is marked undone, and a second undo changes nothing

### Requirement: One card can hold several actions
A proposal SHALL hold one to 20 actions, each checked against its schema. All actions in one assistant message that need the owner SHALL become one approval, with one item per action. The run SHALL then end without waiting for the owner.

#### Scenario: Valid proposal
- **WHEN** Pi proposes `outbox.append` with valid arguments
- **THEN** a pending approval with one item is saved, the run ends as waiting for approval, and its process exits

#### Scenario: Several actions
- **WHEN** Pi proposes three `outbox.append` actions, in one call or in several calls of one message
- **THEN** one approval with three items is saved

#### Scenario: Mixed levels
- **WHEN** one message proposes a `direct` action and an `ask` action
- **THEN** the first is done at once and only the second is on the card

#### Scenario: Invalid proposal
- **WHEN** Pi proposes an unknown action or invalid arguments
- **THEN** nothing from that call is done or saved, and Pi is told why and can correct it once in the same run

### Requirement: Approvals outlive every process
A pending approval SHALL remain, unchanged, after the Pi process ends and after the service is killed and started again.

#### Scenario: Killed while waiting
- **WHEN** the service is killed with an approval pending and starts again
- **THEN** the same approval is listed with the same items and digest

### Requirement: The owner approves what was shown
An approval SHALL show each real action name and its arguments. Text written by Pi SHALL be marked as Pi's. A decision SHALL carry the digest of the card as shown, and the service SHALL refuse one that does not match.

#### Scenario: Wrong digest
- **WHEN** a decision carries another digest
- **THEN** the service answers 409 with the current card, and the approval stays pending

#### Scenario: Misleading explanation
- **WHEN** Pi's explanation describes something other than the arguments
- **THEN** the approval still shows the real arguments, with the explanation marked as Pi's

### Requirement: The owner can choose, edit and answer
The owner SHALL be able to approve some items and skip others in one decision, change an item's arguments before approving, and decline with a note.

#### Scenario: Some items skipped
- **WHEN** the owner approves two of three items
- **THEN** those two run and the third is marked skipped

#### Scenario: Edited before approval
- **WHEN** the owner changes an item's text and approves the new card
- **THEN** the changed text is what is carried out, and both versions are kept

#### Scenario: Invalid edit
- **WHEN** an edit does not fit the action's schema
- **THEN** the service answers 400 with the field, and the card is unchanged

#### Scenario: Edit needs a stricter level
- **WHEN** an edit makes an item need a fingerprint
- **THEN** the new card says so and a plain approval is refused

### Requirement: Pi carries on after a decision
Pi MAY state a next step in a proposal, and the card SHALL show it. After a decision the service SHALL start one follow-up run in the same conversation when there is a next step and at least one item was done, when an item failed, or when the owner left a note. The follow-up SHALL be told the final arguments and outcome of every item. It SHALL have the same role and limits, and anything it proposes SHALL go through its own level.

#### Scenario: Next step
- **WHEN** Pi proposes an action with a next step and the owner approves
- **THEN** after the action is done, a follow-up run starts in the same conversation and knows the outcome

#### Scenario: Declined with a note
- **WHEN** the owner declines with the note "make it Tuesday"
- **THEN** nothing is done, and a follow-up run receives the note as the owner's words

#### Scenario: Declined
- **WHEN** the owner declines without a note
- **THEN** the approval is declined, the outbox is unchanged and no run starts

#### Scenario: Nothing left to do
- **WHEN** an approved action is done and Pi stated no next step
- **THEN** no run starts

#### Scenario: Killed before the follow-up
- **WHEN** the service is killed after the action is done and before the follow-up starts
- **THEN** after a restart the follow-up starts once

#### Scenario: Conversation cannot be reopened
- **WHEN** the saved conversation is missing or damaged
- **THEN** the follow-up starts a new conversation with the original request and the recorded outcomes

### Requirement: An action runs at most once
The service SHALL carry out every action itself, never Pi, and without replaying the conversation. It SHALL record that an action is starting before it starts, and SHALL NOT by itself start the same action twice. Items of one card SHALL be independent: one failing SHALL NOT stop the others.

#### Scenario: Approved once
- **WHEN** the owner approves a card with one item
- **THEN** exactly one line is added to the outbox and the item is done

#### Scenario: Approved twice
- **WHEN** two approvals of the same card arrive together
- **THEN** each item is carried out once and both answers show the same outcome

#### Scenario: Killed before the action starts
- **WHEN** the service is killed after saving the yes and before the action starts
- **THEN** after a restart the action runs once

#### Scenario: Killed during the action
- **WHEN** the service is killed after recording that an action is starting
- **THEN** after a restart that item is unknown, is not run again, and the remaining approved items run once

#### Scenario: One item fails
- **WHEN** the second of three approved items fails
- **THEN** the first and third are done and the second is failed with the reason

### Requirement: An unknown outcome is settled in one tap
For an unknown item the owner SHALL be able to say that it happened, that it did not, or to do it again. Only the owner's choice SHALL start it again, at the item's own level.

#### Scenario: It did happen
- **WHEN** the owner answers that it happened
- **THEN** the item is done, nothing runs again, and any next step continues

#### Scenario: Do it again
- **WHEN** the owner chooses to do it again
- **THEN** it is carried out once more, without a second question

### Requirement: Actions are checked again before running
The service SHALL run the action's re-check just before acting, and SHALL NOT act when it fails. An approval past its expiry SHALL NOT be approved. An action SHALL expire after 7 days unless it sets its own time.

#### Scenario: Situation changed
- **WHEN** the re-check fails after the owner approved
- **THEN** nothing is done for that item and it is failed with the reason

#### Scenario: Expired
- **WHEN** the owner approves an expired card
- **THEN** the service answers 409 and nothing is done
