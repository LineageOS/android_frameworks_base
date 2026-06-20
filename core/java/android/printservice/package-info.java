/*
 * Copyright (C) 2013 The Android Open Source Project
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
 * <p>
 * Provides classes for implementing print services. Print services are plug-in components
 * that know how to talk to printers via some standard protocols. These services serve as a
 * bridge between the system and the printers. Hence, the printer and print protocol specific
 * implementation is factored out of the system and can be independently developed and updated.
 * </p>
 * <p>
 * A print service implementation should extend {@link android.printservice.PrintService}
 * and implement its abstract methods. Also the print service has to follow the contract for
 * managing {@link android.printservice.PrintJob}s.
 * <p/>
 * <p>
 * The system is responsible for starting and stopping a print service depending on whether
 * there are active print jobs for the printers managed by the service. The print service
 * should also perform printer discovery in a timely fashion to ensure good user experience.
 * The interaction between the system and the print service during printer discovery is
 * encapsulated by a {@link android.printservice.PrinterDiscoverySession} instance created
 * by the print service when requested by the system.
 * </p>
 */
package android.printservice;
