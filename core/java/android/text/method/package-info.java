/*
 * Copyright (C) 2008 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

/**
 * <p>Provides classes that monitor or modify keypad input.</p>
 * <p>You can use these classes to modify the type of keypad entry
 * for your application, or decipher the keypresses entered for your specific
 * entry method. For example:</p>
 * <pre>
 * // Set the text to password display style:
 * EditText txtView = (EditText)findViewById(R.id.text);
 * txtView.setTransformationMethod(PasswordTransformationMethod.getInstance());
 *
 * //Set the input style to numbers, rather than qwerty keyboard style.
 * txtView.setInputMethod(DigitsInputMethod.getInstance());
 *
 * // Find out whether the caps lock is on.
 * // 0 is no, 1 is yes, 2 is caps lock on.
 * int active = MultiTapInputMethod.getCapsActive(txtView.getText());
 * </pre>
 */
package android.text.method;
