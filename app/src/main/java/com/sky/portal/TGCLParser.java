package com.sky.portal;

import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class TGCLParser {
    private byte[] data;
    private int offset;

    private static class ClassDef {
        int propNameOffset, propStartIndex, propCount;
        String className = "";
    }

    private static class PropertyDef {
        int type, nameOffset, byteSize, arrayIndex;
        String name = "";
    }

    public TGCLParser(byte[] data) {
        this.data = data;
        this.offset = 0;
    }

    private int readUInt32() {
        int v = ByteBuffer.wrap(data, offset, 4).order(ByteOrder.LITTLE_ENDIAN).getInt();
        offset += 4;
        return v;
    }

    private String readString() {
        int start = offset;
        while (offset < data.length && data[offset] != 0) offset++;
        String s = new String(data, start, offset - start, StandardCharsets.UTF_8);
        offset++; // skip null byte
        return s;
    }

    public JSONObject parseToJson() throws Exception {
        offset = 0;
        String magic = readString();
        if (!"TGCL".equals(magic)) throw new Exception("非 TGCL 文件");

        int version = readUInt32();
        int classLen = readUInt32();
        int propCount = readUInt32();
        int bstNodeCount = readUInt32();
        int objPtrCount = readUInt32();
        int classOffset = readUInt32();
        int propOffset = readUInt32();
        int propNameOffset = readUInt32();
        int bstNodeOffset = readUInt32();
        int fileSize = readUInt32();

        JSONObject root = new JSONObject();
        root.put("version", version);
        root.put("MemorySize", String.valueOf(objPtrCount));
        JSONObject classesJson = new JSONObject();
        JSONObject bstNodesJson = new JSONObject();
        root.put("classes", classesJson);
        root.put("BSTNodes", bstNodesJson);

        // Read Classes
        offset = classOffset;
        List<ClassDef> classes = new ArrayList<>();
        for (int i = 0; i < classLen; i++) {
            ClassDef c = new ClassDef();
            c.propNameOffset = readUInt32();
            c.propStartIndex = readUInt32();
            c.propCount = readUInt32();
            classes.add(c);
        }

        // Read Properties
        List<List<PropertyDef>> allProps = new ArrayList<>();
        for (ClassDef c : classes) {
            List<PropertyDef> props = new ArrayList<>();
            offset = propOffset + c.propStartIndex * 16;
            for (int i = 0; i < c.propCount; i++) {
                PropertyDef p = new PropertyDef();
                p.type = readUInt32();
                p.nameOffset = readUInt32();
                p.byteSize = readUInt32();
                p.arrayIndex = readUInt32();
                props.add(p);
            }
            for (PropertyDef p : props) {
                offset = propNameOffset + p.nameOffset;
                p.name = readString();
            }
            allProps.add(props);
            offset = propNameOffset + c.propNameOffset;
            c.className = readString();
            
            // Populate Meta
            JSONObject cMeta = new JSONObject();
            for (PropertyDef p : props) {
                JSONObject pMeta = new JSONObject();
                pMeta.put("propertyType", p.type);
                pMeta.put("objectByteSize", p.byteSize);
                pMeta.put("arrayIndex", p.arrayIndex);
                cMeta.put(p.name, pMeta);
            }
            classesJson.put(c.className, cMeta);
        }

        // Read BST Nodes
        offset = bstNodeOffset;
        for (int i = 0; i < bstNodeCount; i++) {
            int clsIndex = readUInt32();
            String nodeName = readString();
            JSONObject nodeData = new JSONObject();
            readClass(nodeData, clsIndex, allProps, classes);
            bstNodesJson.put(nodeName, nodeData);
        }

        return root;
    }

    private void readClass(JSONObject json, int index, List<List<PropertyDef>> allProps, List<ClassDef> classes) throws Exception {
        List<PropertyDef> props = allProps.get(index);
        for (PropertyDef p : props) {
            if (p.type == 0) { // General Value
                if (p.byteSize == 1) {
                    json.put(p.name, data[offset++] > 0);
                } else if (p.byteSize == 2) {
                    short val = ByteBuffer.wrap(data, offset, 2).order(ByteOrder.LITTLE_ENDIAN).getShort();
                    offset += 2;
                    json.put(p.name, String.valueOf(val));
                } else if (p.byteSize == 4) {
                    int val = readUInt32();
                    float fval = Float.intBitsToFloat(val);
                    if (fval == 0.0f) json.put(p.name, String.valueOf(val));
                    else json.put(p.name, String.format("%.6f", fval));
                } else if (p.byteSize == 64) { // 矩阵
                    JSONArray mat = new JSONArray();
                    for (int r = 0; r < 4; r++) {
                        JSONArray row = new JSONArray();
                        for (int col = 0; c = 0; col < 4; col++) { // 修正笔误
                            float f = ByteBuffer.wrap(data, offset, 4).order(ByteOrder.LITTLE_ENDIAN).getFloat();
                            offset += 4;
                            row.put(String.valueOf(f));
                        }
                        mat.put(row);
                    }
                    json.put(p.name, mat);
                } else {
                    offset += p.byteSize;
                }
            } else if (p.type == 1) { // String
                json.put(p.name, readString());
            } else if (p.type == 2) { // Clump
                int val = readUInt32();
                json.put("[CLUMP]" + p.name, String.valueOf(val));
            } else if (p.type == 3) { // Array
                int size = readUInt32();
                if (p.arrayIndex != 0xFFFFFFFF) {
                    JSONArray arr = new JSONArray();
                    for (int i = 0; i < size; i++) {
                        JSONObject elem = new JSONObject();
                        readClass(elem, p.arrayIndex, allProps, classes);
                        arr.put(elem);
                    }
                    json.put(p.name, arr);
                } else {
                    JSONArray arr = new JSONArray();
                    for (int i = 0; i < size; i++) arr.put(String.valueOf(readUInt32()));
                    JSONObject clumpData = new JSONObject();
                    clumpData.put("Num", String.valueOf(size));
                    clumpData.put("[CLUMP]data", arr);
                    json.put(p.name, clumpData);
                }
            }
        }
    }
}