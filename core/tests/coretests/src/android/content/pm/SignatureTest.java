/*
 * Copyright (C) 2014 The Android Open Source Project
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

package android.content.pm;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.platform.test.annotations.Presubmit;
import android.platform.test.annotations.RequiresFlagsEnabled;
import android.platform.test.flag.junit.CheckFlagsRule;
import android.platform.test.flag.junit.DeviceFlagsValueProvider;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@android.platform.test.annotations.DisabledOnRavenwood
@Presubmit
@RunWith(AndroidJUnit4.class)
@SmallTest
public class SignatureTest {
    @Rule
    public final CheckFlagsRule mCheckFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule();

    /** Cert A with valid syntax */
    private static final Signature A = new Signature("308201D33082013CA0030201020219373565373461363A31336534333439623635343A2D38303030300D06092A864886F70D01010505003017311530130603550403130C6269736F6E416E64726F6964301E170D3133303432343232323134345A170D3338303432353232323134345A3017311530130603550403130C6269736F6E416E64726F696430819F300D06092A864886F70D010101050003818D00308189028181009214CE08563B77FF3128D3A303254287301263A842D19D5D4EAF024EBEDF864F3802C215B2F3EA85432F3EFF1DB8F591B0854FA7C1C6E4A8A85132FA762CC2D12A8EBD34D8B15C241A91716577F03BB3D2AFFC24367AB1E5E03C387891E34E646E47FAD75B178C1FD077B9199B3ABA6D48E2464801F6592E98245124046E51A90203010001A317301530130603551D25040C300A06082B06010505070303300D06092A864886F70D0101050500038181000B71581EDDC20E8C18C1C140BEE72501A97E04CA12030C51D4C38767B6A9FB5155CF4858C565EF77E5E2C22687C1AAB04BBA2B81C9A73CFB8DE118B624094AAE43D8FC2D585D90839DAFA5033AF7B8C0DE27E6ADAE44C40508CE493E9C80F1F5DA9EC87ECA1844BAB12C83CC8EB5937E1BE36A42CD22086A826E00FB763CD577");
    /** Cert A with malformed syntax */
    private static final Signature M = new Signature("308201D43082013CA0030201020219373565373461363A31336534333439623635343A2D38303030300D06092A864886F70D01010505003017311530130603550403130C6269736F6E416E64726F6964301E170D3133303432343232323134345A170D3338303432353232323134345A3017311530130603550403130C6269736F6E416E64726F696430819F300D06092A864886F70D010101050003818D00308189028181009214CE08563B77FF3128D3A303254287301263A842D19D5D4EAF024EBEDF864F3802C215B2F3EA85432F3EFF1DB8F591B0854FA7C1C6E4A8A85132FA762CC2D12A8EBD34D8B15C241A91716577F03BB3D2AFFC24367AB1E5E03C387891E34E646E47FAD75B178C1FD077B9199B3ABA6D48E2464801F6592E98245124046E51A90203010001A317301530130603551D25040C300A06082B06010505070303300D06092A864886F70D010105050003820081000B71581EDDC20E8C18C1C140BEE72501A97E04CA12030C51D4C38767B6A9FB5155CF4858C565EF77E5E2C22687C1AAB04BBA2B81C9A73CFB8DE118B624094AAE43D8FC2D585D90839DAFA5033AF7B8C0DE27E6ADAE44C40508CE493E9C80F1F5DA9EC87ECA1844BAB12C83CC8EB5937E1BE36A42CD22086A826E00FB763CD577");
    /** Cert B with valid syntax */
    private static final Signature B = new Signature("308204a830820390a003020102020900a1573d0f45bea193300d06092a864886f70d0101050500308194310b3009060355040613025553311330110603550408130a43616c69666f726e6961311630140603550407130d4d6f756e7461696e20566965773110300e060355040a1307416e64726f69643110300e060355040b1307416e64726f69643110300e06035504031307416e64726f69643122302006092a864886f70d0109011613616e64726f696440616e64726f69642e636f6d301e170d3131303931393138343232355a170d3339303230343138343232355a308194310b3009060355040613025553311330110603550408130a43616c69666f726e6961311630140603550407130d4d6f756e7461696e20566965773110300e060355040a1307416e64726f69643110300e060355040b1307416e64726f69643110300e06035504031307416e64726f69643122302006092a864886f70d0109011613616e64726f696440616e64726f69642e636f6d30820120300d06092a864886f70d01010105000382010d00308201080282010100de1b51336afc909d8bcca5920fcdc8940578ec5c253898930e985481cfdea75ba6fc54b1f7bb492a03d98db471ab4200103a8314e60ee25fef6c8b83bc1b2b45b084874cffef148fa2001bb25c672b6beba50b7ac026b546da762ea223829a22b80ef286131f059d2c9b4ca71d54e515a8a3fd6bf5f12a2493dfc2619b337b032a7cf8bbd34b833f2b93aeab3d325549a93272093943bb59dfc0197ae4861ff514e019b73f5cf10023ad1a032adb4b9bbaeb4debecb4941d6a02381f1165e1ac884c1fca9525c5854dce2ad8ec839b8ce78442c16367efc07778a337d3ca2cdf9792ac722b95d67c345f1c00976ec372f02bfcbef0262cc512a6845e71cfea0d020103a381fc3081f9301d0603551d0e0416041478a0fc4517fb70ff52210df33c8d32290a44b2bb3081c90603551d230481c13081be801478a0fc4517fb70ff52210df33c8d32290a44b2bba1819aa48197308194310b3009060355040613025553311330110603550408130a43616c69666f726e6961311630140603550407130d4d6f756e7461696e20566965773110300e060355040a1307416e64726f69643110300e060355040b1307416e64726f69643110300e06035504031307416e64726f69643122302006092a864886f70d0109011613616e64726f696440616e64726f69642e636f6d820900a1573d0f45bea193300c0603551d13040530030101ff300d06092a864886f70d01010505000382010100977302dfbf668d7c61841c9c78d2563bcda1b199e95e6275a799939981416909722713531157f3cdcfea94eea7bb79ca3ca972bd8058a36ad1919291df42d7190678d4ea47a4b9552c9dfb260e6d0d9129b44615cd641c1080580e8a990dd768c6ab500c3b964e185874e4105109d94c5bd8c405deb3cf0f7960a563bfab58169a956372167a7e2674a04c4f80015d8f7869a7a4139aecbbdca2abc294144ee01e4109f0e47a518363cf6e9bf41f7560e94bdd4a5d085234796b05c7a1389adfd489feec2a107955129d7991daa49afb3d327dc0dc4fe959789372b093a89c8dbfa41554f771c18015a6cb242a17e04d19d55d3b4664eae12caf2a11cd2b836e");

    // The following are the String hex DER encoding of the rsa-2048_2 signing certificate with the
    // original being the version currently in the tree, and the modified version omitting the
    // optional NULL / 00 byte for the RSA signature algorithm specification since this is an
    // accepted encoding.
    private static final Signature ORIGINAL_SIGNATURE =
            new Signature("308202fb308201e3a003020102020900d87b0146092a9f4f300d06092a86"
                    + "4886f70d01010b050030133111300f06035504030c087273612d32303438"
                    + "301e170d3138303631393030303530305a170d3238303631363030303530"
                    + "305a30153113301106035504030c0a7273612d323034385f323082012230"
                    + "0d06092a864886f70d01010105000382010f003082010a0282010100b830"
                    + "85c1091e5770e410f8b593f769e798ca2f05095c7af16bee45ca49d48c02"
                    + "6d7774de0893c9cdd8f0e96bec3ebb63968b7425be5c4f19f69347778ddd"
                    + "5def5a44dea471b855ca7cd57dee4f282798b77755620c61f1e42a3ba039"
                    + "7fa0e92631758e4a91991e818a9b03c39b7c3f08a2274de39e869ea5d1af"
                    + "9d0a70c4711fee2cd6b5ef971c13db247e80bea5c2515947c3e0a9238276"
                    + "36166a7d26bad05e32e6178a178985e3ef7b24f383a2955e157bd2d5572d"
                    + "604637c9cb01bae999cb743d2e9d84d3b28fed23fba0a01e820d2e45ea9e"
                    + "a957287c140448fe2231e7f0f3a421aa44f2b1f1b7ab749f46699b4cb9e8"
                    + "bc0c528e3419e68673189b8141710203010001a350304e301d0603551d0e"
                    + "041604143fcd56b932491136e9b72d61254cfa8b3fdf5c91301f0603551d"
                    + "2304183016801417022d73107f389b3912eb6a21b30186592c1d6f300c06"
                    + "03551d13040530030101ff300d06092a864886f70d01010b050003820101"
                    + "00221829b5b3d1bc95f210b05612b7506ac83d5ebe0d601b46bc7be32d1c"
                    + "aa194f232ae839d49212c986cad85030c55dbe4bc718ba9d03d83042a624"
                    + "364585410aa909f8fdf9825d10a4ca26d30efd94c04c9c8dd000845ebe58"
                    + "428f62bc0012636a5f8937d05db3c6b0487272e1b7809d58ad30b78a6111"
                    + "8641e899ff19bd3244c12385d1b418360fc0af69cd60d75fde80abaf294b"
                    + "23151aab4a69ff90abbd94f848c28b05f8a68ab7f1192df567d4c4baf0e6"
                    + "6b5467db1c1f0ce866892bc2df43caff13ec375c6f6a5947b490e64dd355"
                    + "33813b679843c82390df2d68dd51ebef77599c0d0cd1674cec9207f5572c"
                    + "f91d28b457725eb7de330e18bcc674fd07");

    private static final Signature MODIFIED_SIGNATURE =
            new Signature("308202f9308201e3a003020102020900d87b0146092a9f4f300d06092a86"
                    + "4886f70d01010b050030133111300f06035504030c087273612d32303438"
                    + "301e170d3138303631393030303530305a170d3238303631363030303530"
                    + "305a30153113301106035504030c0a7273612d323034385f323082012230"
                    + "0d06092a864886f70d01010105000382010f003082010a0282010100b830"
                    + "85c1091e5770e410f8b593f769e798ca2f05095c7af16bee45ca49d48c02"
                    + "6d7774de0893c9cdd8f0e96bec3ebb63968b7425be5c4f19f69347778ddd"
                    + "5def5a44dea471b855ca7cd57dee4f282798b77755620c61f1e42a3ba039"
                    + "7fa0e92631758e4a91991e818a9b03c39b7c3f08a2274de39e869ea5d1af"
                    + "9d0a70c4711fee2cd6b5ef971c13db247e80bea5c2515947c3e0a9238276"
                    + "36166a7d26bad05e32e6178a178985e3ef7b24f383a2955e157bd2d5572d"
                    + "604637c9cb01bae999cb743d2e9d84d3b28fed23fba0a01e820d2e45ea9e"
                    + "a957287c140448fe2231e7f0f3a421aa44f2b1f1b7ab749f46699b4cb9e8"
                    + "bc0c528e3419e68673189b8141710203010001a350304e301d0603551d0e"
                    + "041604143fcd56b932491136e9b72d61254cfa8b3fdf5c91301f0603551d"
                    + "2304183016801417022d73107f389b3912eb6a21b30186592c1d6f300c06"
                    + "03551d13040530030101ff300b06092a864886f70d01010b038201010022"
                    + "1829b5b3d1bc95f210b05612b7506ac83d5ebe0d601b46bc7be32d1caa19"
                    + "4f232ae839d49212c986cad85030c55dbe4bc718ba9d03d83042a6243645"
                    + "85410aa909f8fdf9825d10a4ca26d30efd94c04c9c8dd000845ebe58428f"
                    + "62bc0012636a5f8937d05db3c6b0487272e1b7809d58ad30b78a61118641"
                    + "e899ff19bd3244c12385d1b418360fc0af69cd60d75fde80abaf294b2315"
                    + "1aab4a69ff90abbd94f848c28b05f8a68ab7f1192df567d4c4baf0e66b54"
                    + "67db1c1f0ce866892bc2df43caff13ec375c6f6a5947b490e64dd3553381"
                    + "3b679843c82390df2d68dd51ebef77599c0d0cd1674cec9207f5572cf91d"
                    + "28b457725eb7de330e18bcc674fd07");

    private boolean areExactMatch(Signature[] a, Signature[] b) throws Exception {
        SigningDetails ad1 = new SigningDetails(a,
                SigningDetails.SignatureSchemeVersion.SIGNING_BLOCK_V3);
        SigningDetails bd1 = new SigningDetails(b,
                SigningDetails.SignatureSchemeVersion.SIGNING_BLOCK_V3);
        return Signature.areExactMatch(ad1, bd1);
    }

    @Test
    public void testExactlyEqual() throws Exception {
        assertTrue(areExactMatch(asArray(A), asArray(A)));
        assertTrue(areExactMatch(asArray(M), asArray(M)));

        assertFalse(areExactMatch(asArray(A), asArray(B)));
        assertFalse(areExactMatch(asArray(A), asArray(M)));
        assertFalse(areExactMatch(asArray(M), asArray(A)));

        assertTrue(areExactMatch(asArray(A, M), asArray(M, A)));
    }

    private boolean areEffectiveMatch(Signature[] a, Signature[] b) throws Exception {
        SigningDetails ad1 = new SigningDetails(a,
                SigningDetails.SignatureSchemeVersion.SIGNING_BLOCK_V3);
        SigningDetails bd1 = new SigningDetails(b,
                SigningDetails.SignatureSchemeVersion.SIGNING_BLOCK_V3);
        return Signature.areEffectiveMatch(ad1, bd1);
    }

    @Test
    public void testEffectiveMatch() throws Exception {
        assertTrue(areEffectiveMatch(asArray(A), asArray(A)));
        assertTrue(areEffectiveMatch(asArray(M), asArray(M)));

        assertFalse(areEffectiveMatch(asArray(A), asArray(B)));
        assertTrue(areEffectiveMatch(asArray(A), asArray(M)));
        assertTrue(areEffectiveMatch(asArray(M), asArray(A)));

        assertTrue(areEffectiveMatch(asArray(A, M), asArray(M, A)));
        assertTrue(areEffectiveMatch(asArray(A, B), asArray(M, B)));
        assertFalse(areEffectiveMatch(asArray(A, M), asArray(A, B)));
    }

    @Test
    @RequiresFlagsEnabled(android.security.Flags.FLAG_APK_HYBRID_CHECK_CAPABILITY_RECOVERY)
    public void testEffectiveMatch_signatureAlgorithmParameters() throws Exception {
        // This test verifies that an effective match is reported when the signature algorithm
        // parameters that exist outside the TBSCertificate and Signature portions have a different
        // encoding. In this case, one has a null byte for the algorithm parameters while the other
        // does not.
        assertFalse(Signature.areExactMatch(
                new SigningDetails(asArray(ORIGINAL_SIGNATURE),
                        SigningDetails.SignatureSchemeVersion.SIGNING_BLOCK_V3),
                new SigningDetails(asArray(MODIFIED_SIGNATURE),
                        SigningDetails.SignatureSchemeVersion.SIGNING_BLOCK_V3)));

        assertTrue(Signature.areEffectiveMatch(ORIGINAL_SIGNATURE, MODIFIED_SIGNATURE));
        assertTrue(Signature.areEffectiveMatch(MODIFIED_SIGNATURE, ORIGINAL_SIGNATURE));

        assertTrue(areEffectiveMatch(asArray(ORIGINAL_SIGNATURE), asArray(MODIFIED_SIGNATURE)));
        assertTrue(areEffectiveMatch(asArray(MODIFIED_SIGNATURE), asArray(ORIGINAL_SIGNATURE)));

        assertTrue(areEffectiveMatch(asArray(ORIGINAL_SIGNATURE, A),
                asArray(MODIFIED_SIGNATURE, A)));
        assertTrue(areEffectiveMatch(asArray(A, ORIGINAL_SIGNATURE),
                asArray(MODIFIED_SIGNATURE, A)));
    }

    @Test
    public void testHashCode_doesNotIncludeFlags() throws Exception {
        // Some classes rely on the hash code not including the flags / capabilities for the signer
        // to verify Set membership. This test verifies two signers with the same signature but
        // different flags have the same hash code.
        Signature signatureAWithAllCaps = new Signature(A.toCharsString());
        // There are currently 5 capabilities that can be assigned to a previous signer, although
        // for the purposes of this test all that matters is that the two flag values are distinct.
        signatureAWithAllCaps.setFlags(31);
        Signature signatureAWithNoCaps = new Signature(A.toCharsString());
        signatureAWithNoCaps.setFlags(0);

        assertEquals(signatureAWithAllCaps.hashCode(), signatureAWithNoCaps.hashCode());
    }

    @Test
    public void testEquals_doesNotIncludeFlags() throws Exception {
        // Similar to above some classes rely on equals only comparing the signature arrays
        // for equality without including the flags. This test verifies two signers with the
        // same signature but different flags are still considered equal.
        Signature signatureAWithAllCaps = new Signature(A.toCharsString());
        signatureAWithAllCaps.setFlags(31);
        Signature signatureAWithNoCaps = new Signature(A.toCharsString());
        signatureAWithNoCaps.setFlags(0);

        assertEquals(signatureAWithAllCaps, signatureAWithNoCaps);
    }

    @Test
    @RequiresFlagsEnabled(android.security.Flags.FLAG_APK_PQC_HYBRID_SIGNING)
    public void testExactMatch_v32Hybrid() throws Exception {
        // The V3.2 hybrid signature scheme is intended to support the transition to PQC signing by
        // pairing the established security of a classical signature scheme with a new PQC signature
        // algorithm. When verifying that signatures match exactly, both signatures from the hybrid
        // block must be compared. This test verifies that SigningDetails are only considered exact
        // if both of the hybrid signatures are a match.
        SigningDetails hybridAB = createHybridDetails(A, B);
        SigningDetails hybridAB2 = createHybridDetails(A, B);
        SigningDetails hybridAM = createHybridDetails(A, M);
        SigningDetails hybridMB = createHybridDetails(M, B);
        SigningDetails singleA = new SigningDetails(new Signature[] {A},
                SigningDetails.SignatureSchemeVersion.SIGNING_BLOCK_V3);
        SigningDetails singleB = new SigningDetails(new Signature[] {B},
                SigningDetails.SignatureSchemeVersion.SIGNING_BLOCK_V3);
        SigningDetails singleM = new SigningDetails(new Signature[] {M},
                SigningDetails.SignatureSchemeVersion.SIGNING_BLOCK_V3);

        // A hybrid compared against a single signer should always fail, even if the signer is one
        // of the hybrid signers.
        assertFalse(Signature.areExactMatch(hybridAB, singleA));
        assertFalse(Signature.areExactMatch(hybridAB, singleB));
        assertFalse(Signature.areExactMatch(hybridAB, singleM));
        // Two hybrid signers with a mismatch should fail, even if one of the signers is an exact
        // match.
        assertFalse(Signature.areExactMatch(hybridAB, hybridMB));
        assertFalse(Signature.areExactMatch(hybridAB, hybridAM));
        // Two hybrid signers with the same classical and PQC keys should return true.
        assertTrue(Signature.areExactMatch(hybridAB, hybridAB));
        assertTrue(Signature.areExactMatch(hybridAB, hybridAB2));
    }

    @Test
    @RequiresFlagsEnabled(android.security.Flags.FLAG_APK_PQC_HYBRID_SIGNING)
    public void testEffectiveMatch_v32Hybrid() throws Exception {
        // Similar to the areExactMatch tests above, this test verifies the recover scenario where
        // one of the hybrid keys may be an effective match.
        SigningDetails hybridAB = createHybridDetails(A, B);
        SigningDetails hybridMB = createHybridDetails(M, B);
        SigningDetails hybridBA = createHybridDetails(B, A);
        SigningDetails hybridBM = createHybridDetails(B, M);
        SigningDetails hybridBB = createHybridDetails(B, B);
        SigningDetails hybridMM = createHybridDetails(M, M);
        SigningDetails singleA = new SigningDetails(new Signature[] {A},
                SigningDetails.SignatureSchemeVersion.SIGNING_BLOCK_V3);
        SigningDetails singleB = new SigningDetails(new Signature[] {B},
                SigningDetails.SignatureSchemeVersion.SIGNING_BLOCK_V3);
        SigningDetails singleM = new SigningDetails(new Signature[] {M},
                SigningDetails.SignatureSchemeVersion.SIGNING_BLOCK_V3);

        // A hybrid compared against a single signer should always fail, even if the signer is one
        // of the hybrid signers or an effective match for one of them.
        assertFalse(Signature.areEffectiveMatch(hybridAB, singleA));
        assertFalse(Signature.areEffectiveMatch(hybridAB, singleB));
        assertFalse(Signature.areEffectiveMatch(hybridAB, singleM));
        assertFalse(Signature.areEffectiveMatch(hybridBA, singleM));
        // Two hybrid signers with a mismatch should fail, even if one of the signers is an exact
        // or effective match.
        assertFalse(Signature.areEffectiveMatch(hybridBA, hybridBB));
        assertFalse(Signature.areEffectiveMatch(hybridAB, hybridBB));
        assertFalse(Signature.areEffectiveMatch(hybridAB, hybridMM));
        assertFalse(Signature.areEffectiveMatch(hybridBA, hybridMM));
        // Two hybrid signers with an exact match for one of the keys and an effective match for the
        // other should return true;
        assertTrue(Signature.areEffectiveMatch(hybridAB, hybridMB));
        assertTrue(Signature.areEffectiveMatch(hybridBA, hybridBM));
    }

    @Test
    @RequiresFlagsEnabled({android.security.Flags.FLAG_APK_PQC_HYBRID_SIGNING,
            android.security.Flags.FLAG_APK_HYBRID_CHECK_CAPABILITY_RECOVERY})
    public void testEffectiveMatch_v32Hybrid_signatureAlgorithmParameters() throws Exception {
        // Verifies the hybrid recovery scenario where the classical signer in the hybrid block has
        // an effective match with different signature algorithm parameter encodings.
        SigningDetails hybridOriginal = createHybridDetails(A, ORIGINAL_SIGNATURE);
        SigningDetails hybridModified = createHybridDetails(A, MODIFIED_SIGNATURE);

        assertFalse(Signature.areExactMatch(hybridOriginal, hybridModified));
        assertTrue(Signature.areEffectiveMatch(hybridOriginal, hybridModified));
        assertTrue(Signature.areEffectiveMatch(hybridModified, hybridOriginal));
    }

    private static Signature[] asArray(Signature... s) {
        return s;
    }

    private SigningDetails createHybridDetails(Signature pqcSignature, Signature classicalSignature)
            throws Exception {
        // In a V3.2 hybrid block, the PQC signer is the primary signature, and the classical signer
        // is the next to last entry in the lineage.
        return new SigningDetails(new Signature[] {pqcSignature},
                SigningDetails.SignatureSchemeVersion.SIGNING_BLOCK_V3,
                SigningDetails.SignatureSchemeMinorVersion.MINOR_VERSION_32_HYBRID,
                new Signature[] {classicalSignature, pqcSignature}
        );
    }
}
