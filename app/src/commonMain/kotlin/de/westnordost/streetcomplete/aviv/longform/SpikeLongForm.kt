package de.westnordost.streetcomplete.aviv.longform

/* PHASE 0 SPIKE ONLY: a hard-coded workspace long form. In the real port the schema comes from
 * the workspace (TDEI) and this file goes away. It covers every question kind and both shapes of
 * `quest_answer_dependency` (one object, or an array) and `required_value` (one value, or an
 * array). */

val SPIKE_LONG_FORM: LongFormResponse = longFormJson.decodeFromString(
    LongFormResponse.serializer(),
    """
    {
      "version": "3.2.0",
      "recency_period": 365,
      "elements": [
        {
          "element_type": "Sidewalks",
          "element_type_icon": "aviv_spike_sidewalk",
          "quest_query": "ways with highway = footway and footway = sidewalk",
          "quests": [
            {
              "quest_id": 1,
              "quest_type": "ExclusiveChoice",
              "quest_tag": "surface",
              "quest_title": "What is the surface of this sidewalk?",
              "quest_answer_choices": [
                { "value": "concrete", "choice_text": "Concrete" },
                { "value": "asphalt", "choice_text": "Asphalt" },
                { "value": "paving_stones", "choice_text": "Paving stones" },
                { "value": "other", "choice_text": "Other" }
              ]
            },
            {
              "quest_id": 2,
              "quest_type": "TextEntry",
              "quest_tag": "ext:gig_surface_other",
              "quest_title": "Describe the surface",
              "quest_answer_dependency": { "question_id": 1, "required_value": "other" }
            },
            {
              "quest_id": 3,
              "quest_type": "Numeric",
              "quest_tag": "width",
              "quest_title": "How wide is the sidewalk (inches)?",
              "quest_description": "Measure the narrowest point.",
              "quest_answer_validation": { "min": 12, "max": 240 }
            },
            {
              "quest_id": 4,
              "quest_type": "MultipleChoice",
              "quest_tag": "ext:gig_obstructions",
              "quest_title": "Which obstructions are there?",
              "quest_answer_choices": [
                { "value": "pole", "choice_text": "Pole" },
                { "value": "vegetation", "choice_text": "Vegetation" },
                { "value": "parked_cars", "choice_text": "Parked cars", "choice_follow_up": "Please take a photo of the obstruction." },
                { "value": "none", "choice_text": "None" }
              ]
            },
            {
              "quest_id": 5,
              "quest_type": "ExclusiveChoice",
              "quest_tag": "ext:gig_obstruction_severity",
              "quest_title": "How severe are the obstructions?",
              "quest_answer_dependency": [
                { "question_id": 4, "required_value": ["pole", "vegetation", "parked_cars"] }
              ],
              "quest_answer_choices": [
                { "value": "1", "choice_text": "Passable" },
                { "value": "2", "choice_text": "Passable with difficulty" },
                { "value": "3", "choice_text": "Impassable" }
              ]
            },
            {
              "quest_id": 6,
              "quest_type": "TextEntry",
              "quest_tag": "ext:gig_impassable_note",
              "quest_title": "Why is it impassable?",
              "quest_answer_dependency": { "question_id": 5, "required_value": 3 }
            },
            {
              "quest_id": 7,
              "quest_type": "SomethingFromAFutureSchema",
              "quest_tag": "ext:gig_unknown",
              "quest_title": "Unknown question kinds are skipped"
            }
          ]
        }
      ],
      "custom-icons": [
        { "name": "aviv_spike_sidewalk", "url": "https://pinhead.ink/v25/lantern_lamppost.svg", "type": "quest" }
      ]
    }
    """
)
