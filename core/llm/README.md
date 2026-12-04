# core:llm

Provider-neutral Kotlin streaming contract plus the direct DeepSeek Chat Completions adapter.
The adapter fixes the destination to `https://api.deepseek.com/chat/completions`, disables redirects and
automatic connection retries, and looks up the selected provider's credential per collection. Use
`deepseek-flash` for the initial configuration. Do not store keys in source, build configuration, or
logs. Only send context the user has permitted for remote inference.

Text is streamed separately from tool proposals. A proposal is emitted only after a successfully
completed tool-call stream, with a declared name and a JSON object for the arguments. This is not
authorization or schema validation. The app must validate against the declared schema and apply its
own authorization and confirmation policy; the gateway performs no device actions. A follow-up can
include the assistant's proposal(s) and the corresponding authorized tool result(s). Thinking mode
is disabled to avoid retaining or forwarding provider-specific reasoning.

Own the gateway in the app lifecycle, cancel its collector when a turn is abandoned, and close the
gateway after all consumers stop. Use a separate credential source and fixed HTTPS route for each
future provider. Add `include(":core:llm")` in root settings when integrating, then run
`./gradlew :core:llm:test`. Tests use only synthetic replies and Ktor MockEngine.
