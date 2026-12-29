package com.reandroid.plugin;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class VkPassJniSignatureTest {
    @Test
    public void registrationsMatchJavaNativeDeclarations() throws Exception {
        String source = new String(Files.readAllBytes(
                Paths.get("src/main/jni/vk_pass_renderer.cpp")), StandardCharsets.UTF_8);
        Matcher entries = Pattern.compile("\\{\"(n\\w+)\",\\s*\"([^\"]+)\"").matcher(source);
        Map<String, String> registered = new HashMap<>();
        while (entries.find()) registered.put(entries.group(1), entries.group(2));

        Map<String, String> declared = new HashMap<>();
        for (Method method : VkPassNative.class.getDeclaredMethods()) {
            if (!Modifier.isNative(method.getModifiers())) continue;
            declared.put(method.getName(), MethodType.methodType(
                    method.getReturnType(), method.getParameterTypes()).toMethodDescriptorString());
        }
        assertEquals(declared, registered);
    }
}
