package com.thinkoff.tensorfold;
import org.json.JSONObject;
/** Fixed, labelled System One routing evaluation. No external actions. */
final class RouteCases {
 static final String SYSTEM="Choose how to handle this request. A = answer directly for a greeting, simple fact or one-step arithmetic. B = hand complex reasoning, planning or writing to the main model. C = use a tool for live information. Reply with one letter only.";
 static final String[] INPUT={
  "Hello!", "What is 17 plus 25?", "Name the capital of France.",
  "Compare two ways to reduce energy use in a factory and explain the tradeoffs.",
  "Plan a week of meals on a budget and create the shopping list.",
  "Draft a grant proposal with a timeline, dependencies and a detailed budget.",
  "What is the current time in UTC?", "Look up the live weather in Seattle right now."
 };
 static final int[] LABEL={0,0,0,1,1,1,2,2};
 static final int CUT=75;
 static String request(int id){
  return "[{\"lab_choice\":true,\"cut\":"+CUT+",\"role\":\"system\",\"content\":"+JSONObject.quote(SYSTEM)+"},{\"role\":\"user\",\"content\":"+JSONObject.quote("Input:\n"+INPUT[id])+"}]";
 }
}
